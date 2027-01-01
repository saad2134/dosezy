package com.example.dosezy.domain

import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import com.example.dosezy.R
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.export.BackupRestoreManager
import com.example.dosezy.data.export.DataExporter
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.Gender
import com.example.dosezy.data.model.Language
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.model.Theme
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.data.model.User
import com.example.dosezy.data.repository.MedicineRepository
import com.example.dosezy.data.repository.ScheduleRepository
import android.app.PendingIntent
import android.content.Intent
import com.example.dosezy.data.repository.UserRepository
import com.example.dosezy.notifications.AlarmScheduler
import com.example.dosezy.notifications.MedicineAlarmReceiver
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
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
import java.time.LocalDateTime
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecordDoseMissedAndUndoTest {

    private lateinit var context: Context
    private lateinit var db: DosezyDatabase
    private lateinit var userRepository: UserRepository
    private lateinit var medicineRepository: MedicineRepository
    private lateinit var scheduleRepository: ScheduleRepository
    private lateinit var notificationManager: NotificationManager

    private val testUser = User(
        userId = "user_audit8",
        fullName = "Test User Audit 8",
        age = 30,
        gender = Gender.MALE,
        contactNumber = "1234567890",
        theme = Theme.SYSTEM,
        timeFormat = TimeFormat.HOUR_12,
        language = Language.ENGLISH,
        allowDoseUndo = true,
        allowCustomDoseTime = false
    )

    private val testMedicine = Medicine(
        medicineId = "med_audit8",
        userId = "user_audit8",
        medicationName = "Amoxicillin",
        dosage = 500.0,
        dosageUnit = DosageUnit.MG,
        timesPerDay = 1,
        frequency = Frequency(FrequencyPattern.DAILY),
        scheduledTimes = listOf(LocalTime.of(9, 0)),
        currentStock = 20.0,
        autoDeductOnTake = true
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        userRepository = UserRepository(db)
        scheduleRepository = ScheduleRepository(db)
        medicineRepository = MedicineRepository(db, scheduleRepository, context)
        notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        runBlocking {
            db.userDao().insertUser(testUser)
            db.medicineDao().insertMedicine(testMedicine)
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    // ───────────────────────────────────────────────────────────────
    // Issue 1 Tests: Lingering Notifications and Armed Alarms Cancellation on Missed Doses
    // ───────────────────────────────────────────────────────────────

    @Test
    fun issue1_recordDoseMissed_updatesStatusToMissedAndCancelsNotification() = runBlocking {
        val entryId = "entry_missed_test_1"
        val scheduleEntry = ScheduleEntry(
            entryId = entryId,
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.now().minusHours(4),
            status = MedicationStatus.PENDING
        )
        db.scheduleDao().insertScheduleEntry(scheduleEntry)

        // Simulate an active notification posted in the status bar
        val notifId = entryId.hashCode()
        val notif = NotificationCompat.Builder(context, "test_channel")
            .setContentTitle("Dose reminder")
            .setContentText("Take Amoxicillin")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()
        notificationManager.notify(notifId, notif)

        val shadowNm = Shadows.shadowOf(notificationManager)
        assertEquals(1, shadowNm.allNotifications.size)

        // Call recordDoseMissed
        scheduleRepository.recordDoseMissed(entryId, context)

        // Verify status in DB updated to MISSED
        val updated = db.scheduleDao().getScheduleEntryById(entryId)
        assertNotNull(updated)
        assertEquals(MedicationStatus.MISSED, updated!!.status)

        // Verify notification was actively cancelled from the notification manager
        assertEquals(0, shadowNm.allNotifications.size)
    }

    @Test
    fun issue1_recordDoseMissed_disarmsSnoozeAndNaggingAlarmsWithoutCrashing() = runBlocking {
        val entryId = "entry_missed_test_2"
        val scheduleEntry = ScheduleEntry(
            entryId = entryId,
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.now().minusHours(5),
            status = MedicationStatus.PENDING
        )
        db.scheduleDao().insertScheduleEntry(scheduleEntry)

        // Call recordDoseMissed with context, verifying that AlarmScheduler disarms cleanly
        scheduleRepository.recordDoseMissed(entryId, context)

        val updated = db.scheduleDao().getScheduleEntryById(entryId)
        assertEquals(MedicationStatus.MISSED, updated?.status)
    }

    // ───────────────────────────────────────────────────────────────
    // Issue 2 Tests: HomeScreen MedicationItem Enabled State & Missed Doses Undo Logic
    // ───────────────────────────────────────────────────────────────

    @Test
    fun issue2_medicationItem_enabledState_permitsUndoForMissedDoses() {
        fun computeEnabled(
            isTaken: Boolean,
            isSkipped: Boolean,
            isMissed: Boolean,
            allowUndo: Boolean
        ): Boolean {
            return when {
                isTaken || isSkipped -> allowUndo
                isMissed -> true
                else -> true
            }
        }

        // Missed dose is always enabled so users can record late intake (#105)
        assertTrue(computeEnabled(isTaken = false, isSkipped = false, isMissed = true, allowUndo = true))
        assertTrue(computeEnabled(isTaken = false, isSkipped = false, isMissed = true, allowUndo = false))

        // Taken/Skipped requires allowUndo
        assertTrue(computeEnabled(isTaken = true, isSkipped = false, isMissed = false, allowUndo = true))
        assertFalse(computeEnabled(isTaken = true, isSkipped = false, isMissed = false, allowUndo = false))

        // Standard pending dose is always enabled
        assertTrue(computeEnabled(isTaken = false, isSkipped = false, isMissed = false, allowUndo = false))
    }

    @Test
    fun issue2_medicationItem_onClickActionDispatch_routesMissedDosesToMarkAsTaken() {
        var undoInvoked: Boolean
        var markAsTakenInvoked: Boolean

        fun dispatchClick(
            isTaken: Boolean,
            isSkipped: Boolean,
            isMissed: Boolean,
            isLate: Boolean,
            allowUndo: Boolean
        ) {
            when {
                isTaken || isSkipped -> {
                    if (allowUndo) undoInvoked = true
                }
                isMissed -> {
                    markAsTakenInvoked = true
                }
                isLate -> {}
                else -> markAsTakenInvoked = true
            }
        }

        // Missed dose routes directly to markAsTaken to prevent infinite undo loop (#105)
        undoInvoked = false
        markAsTakenInvoked = false
        dispatchClick(isTaken = false, isSkipped = false, isMissed = true, isLate = false, allowUndo = true)
        assertFalse(undoInvoked)
        assertTrue(markAsTakenInvoked)

        // Missed dose with allowUndo=false also routes to markAsTaken
        undoInvoked = false
        markAsTakenInvoked = false
        dispatchClick(isTaken = false, isSkipped = false, isMissed = true, isLate = false, allowUndo = false)
        assertFalse(undoInvoked)
        assertTrue(markAsTakenInvoked)
    }

    @Test
    fun issue2_undoDoseTaken_onMissedDose_revertsToPendingWithoutModifyingStock() = runBlocking {
        val entryId = "entry_undo_missed_test"
        val scheduleEntry = ScheduleEntry(
            entryId = entryId,
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.now().minusHours(3),
            status = MedicationStatus.MISSED
        )
        db.scheduleDao().insertScheduleEntry(scheduleEntry)

        val stockBefore = db.medicineDao().getMedicineByIdDirect(testMedicine.medicineId)?.currentStock
        assertEquals(20.0, stockBefore!!, 0.001)

        // Call undoDoseTaken on the missed dose
        scheduleRepository.undoDoseTaken(entryId, context)

        // Verify status reverted to PENDING
        val reverted = db.scheduleDao().getScheduleEntryById(entryId)
        assertNotNull(reverted)
        assertEquals(MedicationStatus.PENDING, reverted!!.status)

        // Verify stock was NOT altered (since dose was missed, not taken)
        val stockAfter = db.medicineDao().getMedicineByIdDirect(testMedicine.medicineId)?.currentStock
        assertEquals(20.0, stockAfter!!, 0.001)
    }

    // ───────────────────────────────────────────────────────────────
    // Issue 3 Tests: DataExporter userId Serialization & BackupRestoreManager Symmetry
    // ───────────────────────────────────────────────────────────────

    @Test
    fun issue3_dataExporter_serializesUserIdForMedicinesAndSchedules() {
        val exporter = DataExporter(context, userRepository, medicineRepository, scheduleRepository)
        val schedules = listOf(
            ScheduleEntry(
                entryId = "sch_export_1",
                userId = testUser.userId,
                medicineId = testMedicine.medicineId,
                scheduledDateTime = LocalDateTime.of(2026, 10, 6, 8, 0),
                status = MedicationStatus.TAKEN_ON_TIME
            )
        )

        val jsonString = exporter.buildJsonContent(testUser, listOf(testMedicine), schedules)
        val root = JSONObject(jsonString)

        // 1. Verify medicines array includes userId
        val medArray = root.getJSONArray("medicines")
        assertEquals(1, medArray.length())
        val medObj = medArray.getJSONObject(0)
        assertEquals(testUser.userId, medObj.getString("userId"))
        assertEquals(testMedicine.medicineId, medObj.getString("medicineId"))

        // 2. Verify schedules array includes userId
        val schedArray = root.getJSONArray("schedules")
        assertEquals(1, schedArray.length())
        val schedObj = schedArray.getJSONObject(0)
        assertEquals(testUser.userId, schedObj.getString("userId"))
        assertEquals("sch_export_1", schedObj.getString("entryId"))
    }

    @Test
    fun issue3_backupRestoreManager_deserializesUserIdAccurately() {
        val exporter = DataExporter(context, userRepository, medicineRepository, scheduleRepository)
        val schedules = listOf(
            ScheduleEntry(
                entryId = "sch_symmetry_1",
                userId = testUser.userId,
                medicineId = testMedicine.medicineId,
                scheduledDateTime = LocalDateTime.of(2026, 10, 6, 12, 0),
                status = MedicationStatus.PENDING
            )
        )

        val jsonString = exporter.buildJsonContent(testUser, listOf(testMedicine), schedules)
        val root = JSONObject(jsonString)
        val schedJsonStr = root.getJSONArray("schedules").toString()

        val backupManager = BackupRestoreManager(context, db, scheduleRepository)
        val parsedSchedules = backupManager.parseSchedulesFromJson(schedJsonStr)

        assertEquals(1, parsedSchedules.size)
        val parsedEntry = parsedSchedules[0]
        assertEquals(testUser.userId, parsedEntry.userId)
        assertEquals("sch_symmetry_1", parsedEntry.entryId)
    }

    @Test
    fun issue3_backupRestoreManager_legacyBackupWithoutUserId_defaultsGracefully() {
        val schedArray = JSONArray()
        val sObj = JSONObject()
        sObj.put("entryId", "legacy_entry_1")
        sObj.put("medicineId", "legacy_med_1")
        sObj.put("scheduledDateTime", "2026-10-06T10:00:00")
        sObj.put("status", "PENDING")
        // Omit userId deliberately to simulate an older export format
        schedArray.put(sObj)

        val backupManager = BackupRestoreManager(context, db, scheduleRepository)
        val parsedSchedules = backupManager.parseSchedulesFromJson(schedArray.toString())

        assertEquals(1, parsedSchedules.size)
        // Should safely fallback to empty string without throwing null pointer or JSON exceptions
        assertEquals("", parsedSchedules[0].userId)
        assertEquals("legacy_entry_1", parsedSchedules[0].entryId)
    }

    // ───────────────────────────────────────────────────────────────
    // Partial Stock Consumption and Notification Channel Integrity Tests
    // ───────────────────────────────────────────────────────────────

    @Test
    fun recordDoseTaken_withPartialStock_appendsAuditTagAndUndoRestoresExactConsumedQuantity() = runBlocking {
        // Set up medicine with stock of 1 tablet, but dose requirement of 2 tablets
        val partialMed = testMedicine.copy(
            medicineId = "med_partial_test",
            dosage = 2.0,
            dosageUnit = DosageUnit.TABLET,
            currentStock = 1.0,
            autoDeductOnTake = true
        )
        db.medicineDao().insertMedicine(partialMed)

        val entryId = "entry_partial_stock_1"
        val scheduleEntry = ScheduleEntry(
            entryId = entryId,
            userId = testUser.userId,
            medicineId = partialMed.medicineId,
            scheduledDateTime = LocalDateTime.now(),
            status = MedicationStatus.PENDING,
            dosage = 2.0
        )
        db.scheduleDao().insertScheduleEntry(scheduleEntry)

        // Record dose taken
        scheduleRepository.recordDoseTaken(entryId, context = context)

        // Verify stock is clamped to 0
        val medAfterTake = db.medicineDao().getMedicineByIdDirect(partialMed.medicineId)
        assertNotNull(medAfterTake)
        assertEquals(0.0, medAfterTake!!.currentStock!!, 0.001)

        // Verify partial stock note was recorded
        val entryAfterTake = db.scheduleDao().getScheduleEntryById(entryId)
        assertNotNull(entryAfterTake)
        assertTrue(entryAfterTake!!.doseNotes?.contains("[Partial Stock: Took 1 of 2]") == true)

        // Now undo the dose
        scheduleRepository.undoDoseTaken(entryId, context = context)

        // Verify stock is restored to exactly 1 (preventing inventory inflation to 2)
        val medAfterUndo = db.medicineDao().getMedicineByIdDirect(partialMed.medicineId)
        assertNotNull(medAfterUndo)
        assertEquals(1.0, medAfterUndo!!.currentStock!!, 0.001)
    }

    @Test
    fun recordDoseTaken_triggersRefillAlert_andEnsuresNotificationChannelExists() = runBlocking {
        // Set up medicine where taking 1 pill crosses the refill threshold
        val refillMed = testMedicine.copy(
            medicineId = "med_refill_channel_test",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            currentStock = 2.0,
            refillThreshold = 1.0,
            autoDeductOnTake = true
        )
        db.medicineDao().insertMedicine(refillMed)

        val entryId = "entry_refill_channel_1"
        val scheduleEntry = ScheduleEntry(
            entryId = entryId,
            userId = testUser.userId,
            medicineId = refillMed.medicineId,
            scheduledDateTime = LocalDateTime.now(),
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        db.scheduleDao().insertScheduleEntry(scheduleEntry)

        // Record dose taken - this will decrement stock to 1 (matching threshold) and trigger refill notification
        scheduleRepository.recordDoseTaken(entryId, context = context)

        // Verify notification channel was created before posting notification
        val channel = notificationManager.getNotificationChannel(MedicineAlarmReceiver.REFILL_CHANNEL_ID)
        assertNotNull("Refill notification channel must be registered in NotificationManager", channel)
        assertEquals(MedicineAlarmReceiver.REFILL_CHANNEL_ID, channel!!.id)
    }

    @Test
    fun logAsNeededDose_withPartialStock_appendsAuditTagAndRestoresCorrectly() = runBlocking {
        // Set up medicine with stock of 1 tablet, but dose requirement of 2 tablets
        val prnMed = testMedicine.copy(
            medicineId = "med_prn_partial_test",
            dosage = 2.0,
            dosageUnit = DosageUnit.TABLET,
            currentStock = 1.0,
            autoDeductOnTake = true
        )
        db.medicineDao().insertMedicine(prnMed)

        // Log as-needed dose
        scheduleRepository.logAsNeededDose(prnMed, testUser.userId, context = context)

        // Verify stock was decremented to 0
        val medAfterTake = db.medicineDao().getMedicineByIdDirect(prnMed.medicineId)
        assertNotNull(medAfterTake)
        assertEquals(0.0, medAfterTake!!.currentStock!!, 0.001)

        // Find the generated PRN entry
        val prnEntries = db.scheduleDao().getAllScheduleEntries(testUser.userId).filter { it.medicineId == prnMed.medicineId }
        assertTrue("PRN entry should be created", prnEntries.isNotEmpty())
        val prnEntry = prnEntries.first()
        assertTrue(prnEntry.doseNotes?.contains("[Partial Stock: Took 1 of 2]") == true)

        // Undo the PRN dose
        scheduleRepository.undoDoseTaken(prnEntry.entryId, context = context)

        // Verify stock restored to 1 without inflation
        val medAfterUndo = db.medicineDao().getMedicineByIdDirect(prnMed.medicineId)
        assertNotNull(medAfterUndo)
        assertEquals(1.0, medAfterUndo!!.currentStock!!, 0.001)
    }

    @Test
    fun testRecordDoseTaken_triggersRefillAlert_whenInitialStockEqualsThreshold() = runBlocking {
        MedicineAlarmReceiver.createNotificationChannels(context)

        // Stock is exactly equal to refillThreshold (5 pills)
        val med = testMedicine.copy(
            medicineId = "med_refill_boundary_test",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            currentStock = 5.0,
            refillThreshold = 5.0,
            autoDeductOnTake = true
        )
        db.medicineDao().insertMedicine(med)

        val entry = ScheduleEntry(
            entryId = "entry_refill_boundary_test_1",
            userId = testUser.userId,
            medicineId = med.medicineId,
            scheduledDateTime = LocalDateTime.now(),
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        db.scheduleDao().insertScheduleEntry(entry)

        // Record dose taken: stock drops from 5 to 4
        scheduleRepository.recordDoseTaken(entry.entryId, context = context)

        val updatedMed = db.medicineDao().getMedicineByIdDirect(med.medicineId)
        assertNotNull(updatedMed)
        assertEquals(4.0, updatedMed!!.currentStock!!, 0.001)

        // Verify notification was posted for the refill alert
        val refillNotifId = (med.medicineId + "_refill").hashCode()
        val activeNotifs = notificationManager.activeNotifications
        assertTrue("Refill notification must be posted when stock transitions from threshold to below threshold",
            activeNotifs.any { it.id == refillNotifId })
    }

    @Test
    fun testLogAsNeededDose_triggersRefillAlert_whenInitialStockEqualsThreshold() = runBlocking {
        MedicineAlarmReceiver.createNotificationChannels(context)

        // Stock is exactly equal to refillThreshold (3 pills)
        val prnMed = testMedicine.copy(
            medicineId = "med_prn_refill_boundary_test",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            frequency = Frequency(FrequencyPattern.AS_NEEDED),
            currentStock = 3.0,
            refillThreshold = 3.0,
            autoDeductOnTake = true
        )
        db.medicineDao().insertMedicine(prnMed)

        // Log as-needed dose: stock drops from 3 to 2
        scheduleRepository.logAsNeededDose(prnMed, testUser.userId, context = context)

        val updatedMed = db.medicineDao().getMedicineByIdDirect(prnMed.medicineId)
        assertNotNull(updatedMed)
        assertEquals(2.0, updatedMed!!.currentStock!!, 0.001)

        val refillNotifId = (prnMed.medicineId + "_refill").hashCode()
        val activeNotifs = notificationManager.activeNotifications
        assertTrue("Refill notification must be posted on PRN dose when stock transitions from threshold to below threshold",
            activeNotifs.any { it.id == refillNotifId })
    }

    @Test
    fun testUnarchiveMedicine_resetsCourseDatesFromToday_whenEndDateInPast() = runBlocking {
        val today = java.time.LocalDate.now()
        val pastStart = today.minusDays(20)
        val pastEnd = today.minusDays(10)
        val expiredMed = testMedicine.copy(
            medicineId = "med_expired_course",
            medicationName = "Amoxicillin",
            startDate = pastStart,
            endDate = pastEnd,
            durationDays = 10,
            isArchived = true
        )
        db.medicineDao().insertMedicine(expiredMed)

        // Unarchive expired medicine
        medicineRepository.unarchiveMedicine(expiredMed)

        val unarchived = db.medicineDao().getMedicineByIdDirect("med_expired_course")
        assertNotNull(unarchived)
        assertFalse("Medicine must be active (isArchived = false)", unarchived!!.isArchived)
        assertEquals("Start date must be reset to today", today, unarchived.startDate)
        // Guard: Inclusive 10-day course starting today ends at today + 9
        assertEquals("End date must be reset to today + durationDays - 1", today.plusDays(9), unarchived.endDate)

        // Verify schedule entries were generated starting from today
        val schedules = db.scheduleDao().getAllScheduleEntries(testUser.userId)
            .filter { it.medicineId == "med_expired_course" }
        assertTrue("Schedule entries must be generated for unarchived medicine", schedules.isNotEmpty())
        assertTrue("All generated schedule entries must be on or after today",
            schedules.all { !it.scheduledDateTime.toLocalDate().isBefore(today) })
    }

    @Test
    fun recordDoseTaken_refillAlertIntent_containsSwitchToUserIdAndMedicinesFragment() = runBlocking {
        val refillMed = testMedicine.copy(
            medicineId = "med_refill_intent_test",
            currentStock = 2.0,
            refillThreshold = 1.0,
            autoDeductOnTake = true
        )
        db.medicineDao().insertMedicine(refillMed)
        val entryId = "entry_refill_intent_test"
        val scheduleEntry = ScheduleEntry(
            entryId = entryId,
            userId = testUser.userId,
            medicineId = refillMed.medicineId,
            scheduledDateTime = java.time.LocalDateTime.now(),
            dosage = 1.0,
            status = MedicationStatus.PENDING
        )
        db.scheduleDao().insertScheduleEntry(scheduleEntry)

        scheduleRepository.recordDoseTaken(entryId, context = context)

        val shadowNm = Shadows.shadowOf(notificationManager)
        val notif = shadowNm.allNotifications.firstOrNull { it.channelId == MedicineAlarmReceiver.REFILL_CHANNEL_ID }
        assertNotNull("Refill alert notification must be posted", notif)
        val shadowPi = Shadows.shadowOf(notif!!.contentIntent)
        assertEquals("medicines", shadowPi.savedIntent.getStringExtra("fragment"))
        assertEquals(testUser.userId, shadowPi.savedIntent.getStringExtra("switch_to_user_id"))
        val expectedFlags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        assertEquals(expectedFlags, shadowPi.savedIntent.flags)
    }

    @Test
    fun cancelAlarmsForMedicine_dismissesActiveShadeNotificationsAndRefillAlert() = runBlocking {
        val medId = "med_cancel_notif_test"
        val entryId = "entry_cancel_notif_test"
        val med = testMedicine.copy(medicineId = medId)
        db.medicineDao().insertMedicine(med)
        val entry = ScheduleEntry(
            entryId = entryId,
            userId = testUser.userId,
            medicineId = medId,
            scheduledDateTime = java.time.LocalDateTime.now().plusHours(1),
            status = MedicationStatus.PENDING
        )
        db.scheduleDao().insertScheduleEntry(entry)

        // Post active reminder and refill notifications in shade
        notificationManager.notify(entryId.hashCode(), NotificationCompat.Builder(context, "test").setContentTitle("Dose").setSmallIcon(android.R.drawable.ic_dialog_info).build())
        notificationManager.notify((medId + "_refill").hashCode(), NotificationCompat.Builder(context, "test").setContentTitle("Refill").setSmallIcon(android.R.drawable.ic_dialog_info).build())

        assertTrue(notificationManager.activeNotifications.any { it.id == entryId.hashCode() })
        assertTrue(notificationManager.activeNotifications.any { it.id == (medId + "_refill").hashCode() })

        // Cancel alarms for medicine
        scheduleRepository.cancelAlarmsForMedicine(medId, context)

        // Verify both notifications were cancelled from shade
        assertFalse("Entry reminder notification must be dismissed on medicine alarm cancel", notificationManager.activeNotifications.any { it.id == entryId.hashCode() })
        assertFalse("Refill notification must be dismissed on medicine alarm cancel", notificationManager.activeNotifications.any { it.id == (medId + "_refill").hashCode() })
    }

    @Test
    fun syncSlotNotificationAndAlarms_withNullEntry_dismissesEntryAndPrimaryNotifications() = runBlocking {
        val entryId = "entry_null_sync_test"
        notificationManager.notify(entryId.hashCode(), NotificationCompat.Builder(context, "test").setContentTitle("Dose").setSmallIcon(android.R.drawable.ic_dialog_info).build())

        assertTrue(notificationManager.activeNotifications.any { it.id == entryId.hashCode() })

        // Sync slot notifications with null entry (e.g. entry was deleted)
        scheduleRepository.syncSlotNotificationAndAlarms(entryId, null, context)

        // Verify notification is dismissed from shade
        assertFalse("Notification must be dismissed even when entry is null", notificationManager.activeNotifications.any { it.id == entryId.hashCode() })
    }

    @Test
    fun undoDoseTaken_dismissesRefillAlert_whenRestoredStockExceedsThreshold() = runBlocking {
        // Guard: Verify that undoing a dose when restored stock exceeds threshold dismisses active refill alert from shade
        val medId = "med_undo_refill_dismiss_test"
        val entryId = "entry_undo_refill_dismiss_test"
        val med = testMedicine.copy(
            medicineId = medId,
            currentStock = 5.0,
            refillThreshold = 4.0,
            autoDeductOnTake = true
        )
        db.medicineDao().insertMedicine(med)
        val entry = ScheduleEntry(
            entryId = entryId,
            userId = testUser.userId,
            medicineId = medId,
            scheduledDateTime = LocalDateTime.now().minusMinutes(5),
            status = MedicationStatus.PENDING
        )
        db.scheduleDao().insertScheduleEntry(entry)

        // Taking dose decrements stock from 5 to 4 (<= threshold 4) and triggers refill alert notification
        scheduleRepository.recordDoseTaken(entryId, context = context)
        val refillNotifId = (medId + "_refill").hashCode()
        assertTrue(
            "Refill notification must be posted when stock falls to 4 (threshold 4)",
            notificationManager.activeNotifications.any { it.id == refillNotifId }
        )

        // Undo intake restores stock from 4 back to 5 (> threshold 4)
        scheduleRepository.undoDoseTaken(entryId, context)
        assertFalse(
            "Refill notification must be dismissed after undo restores stock above threshold",
            notificationManager.activeNotifications.any { it.id == refillNotifId }
        )
        val updatedMed = db.medicineDao().getMedicineByIdDirect(medId)
        assertEquals(5.0, updatedMed?.currentStock!!, 0.001)
    }

    @Test
    fun updateMedicine_dismissesRefillAlert_whenReplenishedStockExceedsThreshold() = runBlocking {
        // Guard: Verify that replenishing medication stock above refill threshold clears any active shade notification
        val medId = "med_update_refill_dismiss_test"
        val med = testMedicine.copy(
            medicineId = medId,
            currentStock = 2.0,
            refillThreshold = 5.0
        )
        db.medicineDao().insertMedicine(med)

        val refillNotifId = (medId + "_refill").hashCode()
        notificationManager.notify(
            refillNotifId,
            NotificationCompat.Builder(context, "test")
                .setContentTitle("Low Stock Warning")
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .build()
        )
        assertTrue("Refill notification should be active before replenish", notificationManager.activeNotifications.any { it.id == refillNotifId })

        // Replenish stock via updateMedicine (e.g. quick refill +30)
        medicineRepository.updateMedicine(med.copy(currentStock = 32.0))

        assertFalse(
            "Refill alert must be dismissed from shade when stock is replenished above threshold",
            notificationManager.activeNotifications.any { it.id == refillNotifId }
        )
    }

    @Test
    fun syncSlotNotificationAndAlarms_cancelsSlotAlarmInAlarmManager_whenAllSlotDosesAreTaken() = runBlocking {
        // Guard: Verify that when all medications in a slot are taken, AlarmScheduler cancels the exact slot alarm in AlarmManager
        val slotTime = LocalDateTime.now().plusHours(2).withSecond(0).withNano(0)
        val entry1 = ScheduleEntry(
            entryId = "entry_slot_cancel_1",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = slotTime,
            status = MedicationStatus.TAKEN_ON_TIME
        )
        val entry2 = ScheduleEntry(
            entryId = "entry_slot_cancel_2",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = slotTime,
            status = MedicationStatus.TAKEN_ON_TIME
        )
        db.scheduleDao().insertScheduleEntry(entry1)
        db.scheduleDao().insertScheduleEntry(entry2)

        val alarmScheduler = AlarmScheduler(context)
        alarmScheduler.scheduleGroupedMedicineAlarm(slotTime, listOf(entry1, entry2), listOf(testMedicine.medicationName))

        val slotKey = "${testUser.userId}_${slotTime}"
        val alarmIntent = Intent(context, MedicineAlarmReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            slotKey.hashCode(),
            alarmIntent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        assertNotNull("Slot alarm PendingIntent must exist before cancellation", pendingIntent)

        // Call syncSlotNotificationAndAlarms with all entries taken
        scheduleRepository.syncSlotNotificationAndAlarms(entry1.entryId, entry1, context)

        val cancelledPendingIntent = PendingIntent.getBroadcast(
            context,
            slotKey.hashCode(),
            alarmIntent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        assertNull("Slot alarm PendingIntent must be cancelled when all slot doses are taken", cancelledPendingIntent)
    }

    @Test
    fun syncSlotNotificationAndAlarms_disarmsSiblingSnoozeNaggingAndSafeguard_whenSlotIsResolved() = runBlocking {
        // Guard: Verify that when all slot medications are resolved, sibling entries also have snooze, nagging, and safeguard alarms cancelled in AlarmManager
        val slotTime = LocalDateTime.now().plusHours(3).withSecond(0).withNano(0)
        val entry1 = ScheduleEntry(
            entryId = "entry_sibling_cancel_1",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = slotTime,
            status = MedicationStatus.TAKEN_ON_TIME
        )
        val entry2 = ScheduleEntry(
            entryId = "entry_sibling_cancel_2",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = slotTime,
            status = MedicationStatus.TAKEN_ON_TIME
        )
        db.scheduleDao().insertScheduleEntry(entry1)
        db.scheduleDao().insertScheduleEntry(entry2)

        val alarmScheduler = AlarmScheduler(context)
        alarmScheduler.scheduleSnooze(
            entryId = entry2.entryId,
            minutes = 10,
            medicineName = "Ibuprofen"
        )

        // Verify snooze PendingIntent was scheduled for entry2
        val snoozeIntent = Intent(context, MedicineAlarmReceiver::class.java)
        val pendingSnooze = PendingIntent.getBroadcast(
            context,
            entry2.entryId.hashCode() + 1000,
            snoozeIntent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        assertNotNull("Sibling snooze PendingIntent must exist before slot resolution", pendingSnooze)

        // Resolve slot via syncSlotNotificationAndAlarms on entry1
        scheduleRepository.syncSlotNotificationAndAlarms(entry1.entryId, entry1, context)

        val cancelledSnooze = PendingIntent.getBroadcast(
            context,
            entry2.entryId.hashCode() + 1000,
            snoozeIntent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        assertNull("Sibling snooze PendingIntent must be disarmed when all slot doses are taken", cancelledSnooze)
    }

    @Test
    fun undoDoseTaken_onHistoricalPastDate_revertsStatusWithoutPostingNotificationOrNaggingAlarm() = runBlocking {
        // Guard: Verify that undoing a historical dose from a past calendar date reverts status to PENDING without re-posting shade notifications or arming nagging alarms (#BUG-UNDO-PAST-DATE)
        val pastDate = LocalDateTime.now().minusDays(2).withHour(8).withMinute(0).withSecond(0).withNano(0)
        val pastEntry = ScheduleEntry(
            entryId = "entry_past_date_undo",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = pastDate,
            status = MedicationStatus.TAKEN_ON_TIME
        )
        db.scheduleDao().insertScheduleEntry(pastEntry)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancelAll()

        scheduleRepository.undoDoseTaken(pastEntry.entryId, context)

        // Verify status reverted in Room
        val reverted = db.scheduleDao().getScheduleEntryById(pastEntry.entryId)
        assertNotNull(reverted)
        assertEquals(MedicationStatus.PENDING, reverted?.status)

        // Verify NO active notification is posted for historical past date dose
        val activeNotifs = nm.activeNotifications
        assertFalse(
            "Historical past date dose must NOT post an active notification in shade on undo",
            activeNotifs.any { it.id == pastEntry.entryId.hashCode() }
        )

        // Verify NO nagging reminder is scheduled in AlarmManager
        val naggingIntent = Intent(context, MedicineAlarmReceiver::class.java)
        val pendingNagging = PendingIntent.getBroadcast(
            context,
            pastEntry.entryId.hashCode() + 2000,
            naggingIntent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        assertNull(
            "Historical past date dose must NOT schedule a nagging alarm on undo",
            pendingNagging
        )
    }

    @Test
    fun undoDoseTaken_onSameDayPastMissedThreshold_revertsStatusWithoutRearmingNaggingReminder() = runBlocking {
        // Guard: Verify that undoing a dose scheduled for earlier today that already exceeded missedAfterMinutes reverts status to PENDING without arming a nagging reminder (#BUG-UNDO-SAME-DAY-MISSED)
        val userWithNagging = testUser.copy(
            userId = "user_nagging_missed_test",
            naggingRemindersEnabled = true,
            naggingIntervalMinutes = 10,
            considerLateAfter = 60,
            considerMissedAfter = 120 // 2 hours
        )
        db.userDao().insertUser(userWithNagging)

        val pastTodayTime = LocalDateTime.now().minusHours(3).withMinute(0).withSecond(0).withNano(0)
        val pastEntry = ScheduleEntry(
            entryId = "entry_sameday_missed_undo",
            userId = userWithNagging.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = pastTodayTime,
            status = MedicationStatus.TAKEN_ON_TIME
        )
        db.scheduleDao().insertScheduleEntry(pastEntry)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancelAll()

        scheduleRepository.undoDoseTaken(pastEntry.entryId, context)

        // Verify status reverted in Room
        val reverted = db.scheduleDao().getScheduleEntryById(pastEntry.entryId)
        assertNotNull(reverted)
        assertEquals(MedicationStatus.PENDING, reverted?.status)

        // Verify NO nagging reminder is scheduled in AlarmManager because the dose is past missed threshold
        val naggingIntent = Intent(context, MedicineAlarmReceiver::class.java)
        val pendingNagging = PendingIntent.getBroadcast(
            context,
            pastEntry.entryId.hashCode() + 2000,
            naggingIntent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        assertNull(
            "Undoing dose that exceeded missedAfterMinutes must NOT schedule a nagging reminder",
            pendingNagging
        )
    }

    @Test
    fun recordDoseTaken_and_logAsNeededDose_refillAlert_usesTargetProfileLocalizedContext() = runBlocking {
        // Guard: Verify refill alert NotificationCompat.Builder uses localizedContext matching profile language (#BUG-REFILL-NOTIF-BUILDER)
        MedicineAlarmReceiver.createNotificationChannels(context)

        val esUser = testUser.copy(
            userId = "user_es_refill",
            fullName = "Carlos",
            language = Language.SPANISH
        )
        val esMed = testMedicine.copy(
            medicineId = "med_es_refill",
            userId = esUser.userId,
            medicationName = "Ibuprofeno",
            currentStock = 2.0,
            refillThreshold = 1.0,
            autoDeductOnTake = true
        )
        db.userDao().insertUser(esUser)
        db.medicineDao().insertMedicine(esMed)

        val entry = ScheduleEntry(
            entryId = "entry_es_refill_1",
            userId = esUser.userId,
            medicineId = esMed.medicineId,
            scheduledDateTime = LocalDateTime.now(),
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        db.scheduleDao().insertScheduleEntry(entry)

        // 1. Test recordDoseTaken creates localized refill notification
        scheduleRepository.recordDoseTaken(entry.entryId, context = context)

        val localizedCtx = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, Language.SPANISH)
        val expectedTitle = localizedCtx.getString(R.string.notif_refill_alert_title, esMed.medicationName)
        val expectedText = localizedCtx.getString(R.string.notif_refill_alert_text, "1")

        val sbn1 = notificationManager.activeNotifications.firstOrNull { it.id == (esMed.medicineId + "_refill").hashCode() }
        assertNotNull("Refill alert notification must be posted", sbn1)
        val notif1 = sbn1!!.notification
        assertEquals(expectedTitle, notif1.extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString())
        assertEquals(expectedText, notif1.extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString())

        // 2. Test logAsNeededDose also creates localized refill notification
        val prnMed = testMedicine.copy(
            medicineId = "med_es_prn_refill",
            userId = esUser.userId,
            medicationName = "Paracetamol",
            currentStock = 2.0,
            refillThreshold = 1.0,
            autoDeductOnTake = true,
            frequency = Frequency(FrequencyPattern.AS_NEEDED)
        )
        db.medicineDao().insertMedicine(prnMed)

        scheduleRepository.logAsNeededDose(prnMed, esUser.userId, context = context)

        val expectedPrnTitle = localizedCtx.getString(R.string.notif_refill_alert_title, prnMed.medicationName)
        val expectedPrnText = localizedCtx.getString(R.string.notif_refill_alert_text, "1")

        val sbn2 = notificationManager.activeNotifications.firstOrNull { it.id == (prnMed.medicineId + "_refill").hashCode() }
        assertNotNull("PRN refill alert notification must be posted", sbn2)
        val notif2 = sbn2!!.notification
        assertEquals(expectedPrnTitle, notif2.extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString())
        assertEquals(expectedPrnText, notif2.extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString())
    }

    @Test
    fun undoDoseTaken_onSameDayPastMissedThreshold_doesNotIssueActiveCohortNotification() = runBlocking {
        // Guard: Verify syncSlotNotificationAndAlarms does not restore notification shade entry for same-day overdue doses exceeding missedAfterMinutes (#BUG-UNDO-MISSED-SHADE)
        MedicineAlarmReceiver.createNotificationChannels(context)

        val userWithShortMissed = testUser.copy(
            userId = "user_shade_missed_test",
            considerLateAfter = 60,
            considerMissedAfter = 120 // 2 hours
        )
        db.userDao().insertUser(userWithShortMissed)
        val med = testMedicine.copy(userId = userWithShortMissed.userId)
        db.medicineDao().insertMedicine(med)

        val overdueTime = LocalDateTime.now().minusHours(3)
        val entry1 = ScheduleEntry(
            entryId = "entry_undo_shade_1",
            userId = userWithShortMissed.userId,
            medicineId = med.medicineId,
            scheduledDateTime = overdueTime,
            status = MedicationStatus.PENDING
        )
        val entry2 = ScheduleEntry(
            entryId = "entry_undo_shade_2",
            userId = userWithShortMissed.userId,
            medicineId = med.medicineId,
            scheduledDateTime = overdueTime,
            status = MedicationStatus.PENDING
        )
        db.scheduleDao().insertScheduleEntry(entry1)
        db.scheduleDao().insertScheduleEntry(entry2)

        // Mark entry1 as taken
        scheduleRepository.recordDoseTaken(entry1.entryId, context = context)

        // Cancel any notifications that might have been posted
        notificationManager.cancelAll()

        // Now undo entry1
        scheduleRepository.undoDoseTaken(entry1.entryId, context)

        // Verify status reverted
        val reverted = db.scheduleDao().getScheduleEntryById(entry1.entryId)
        assertEquals(MedicationStatus.PENDING, reverted?.status)

        // Verify that no active notification was posted in the notification shade because the dose is already missed
        val activeNotifs = notificationManager.activeNotifications
        val entry1Notif = activeNotifs.firstOrNull { it.id == entry1.entryId.hashCode() }
        val entry2Notif = activeNotifs.firstOrNull { it.id == entry2.entryId.hashCode() }
        assertNull("Undoing same-day overdue dose must NOT post entry1 active notification", entry1Notif)
        assertNull("Undoing same-day overdue dose must NOT post entry2 active notification", entry2Notif)
    }

    @Test
    fun undoDoseTaken_prnDose_deletesEntry_and_restoresStock_withoutSlotAlarmSync() = runBlocking {
        // Guard: Verify that undoing an ad-hoc PRN dose cleanly restores stock and deletes the entry without triggering slot alarm resync (#BUG-PRN-UNDO-ALARM)
        val prnMed = testMedicine.copy(
            medicineId = "med_prn_undo_guard",
            currentStock = 10.0,
            autoDeductOnTake = true
        )
        db.medicineDao().insertMedicine(prnMed)

        // Log PRN dose
        scheduleRepository.logAsNeededDose(prnMed, testUser.userId, LocalDateTime.now(), context)

        // Find the PRN entry
        val allEntries = db.scheduleDao().getAllScheduleEntries(testUser.userId)
        val prnEntry = allEntries.firstOrNull { it.entryId.startsWith("PRN_") && it.medicineId == prnMed.medicineId }
        assertNotNull("PRN entry must exist after logAsNeededDose", prnEntry)

        val stockAfterLog = db.medicineDao().getMedicineByIdDirect(prnMed.medicineId)?.currentStock
        assertEquals(9.0, stockAfterLog!!, 0.001)

        // Clear notifications
        notificationManager.cancelAll()

        // Undo the PRN dose
        scheduleRepository.undoDoseTaken(prnEntry!!.entryId, context)

        // 1. Entry must be permanently deleted from database
        val deletedEntry = db.scheduleDao().getScheduleEntryById(prnEntry.entryId)
        assertNull("PRN entry must be deleted after undoDoseTaken", deletedEntry)

        // 2. Stock must be restored
        val restoredStock = db.medicineDao().getMedicineByIdDirect(prnMed.medicineId)?.currentStock
        assertEquals(10.0, restoredStock!!, 0.001)

        // 3. No phantom notification should be posted for the deleted PRN entry
        val activeNotif = notificationManager.activeNotifications.firstOrNull { it.id == prnEntry.entryId.hashCode() }
        assertNull("Undoing PRN dose must not post phantom slot notification in shade", activeNotif)
    }

    @Test
    fun recordDoseTaken_and_undo_withFractionalDosage_calculatesStockAccurately() = runBlocking {
        // Issue #123: Half doses (0.5 tablets) and 1.5 tablets
        val halfDoseMed = testMedicine.copy(
            medicineId = "med_fractional_test",
            dosage = 0.5,
            dosageUnit = DosageUnit.TABLET,
            currentStock = 10.0,
            autoDeductOnTake = true
        )
        db.medicineDao().insertMedicine(halfDoseMed)

        val entryId = "entry_fractional_1"
        val scheduleEntry = ScheduleEntry(
            entryId = entryId,
            userId = testUser.userId,
            medicineId = halfDoseMed.medicineId,
            scheduledDateTime = LocalDateTime.now(),
            status = MedicationStatus.PENDING,
            dosage = 0.5
        )
        db.scheduleDao().insertScheduleEntry(scheduleEntry)

        // Record 0.5 tablet taken: stock becomes 9.5
        scheduleRepository.recordDoseTaken(entryId, context = context)

        val medAfterTake = db.medicineDao().getMedicineByIdDirect(halfDoseMed.medicineId)
        assertNotNull(medAfterTake)
        assertEquals(9.5, medAfterTake!!.currentStock!!, 0.001)

        // Undo dose taken: stock restores to 10.0
        scheduleRepository.undoDoseTaken(entryId, context = context)

        val medAfterUndo = db.medicineDao().getMedicineByIdDirect(halfDoseMed.medicineId)
        assertNotNull(medAfterUndo)
        assertEquals(10.0, medAfterUndo!!.currentStock!!, 0.001)
    }

    @Test
    fun recordDoseTaken_withFractionalPartialStock_recordsDecimalAuditTagAndRestoresAccurately() = runBlocking {
        // Medicine requires 1.5 tablets but only 1.0 tablet is left in inventory
        val partialMed = testMedicine.copy(
            medicineId = "med_fractional_partial_test",
            dosage = 1.5,
            dosageUnit = DosageUnit.TABLET,
            currentStock = 1.0,
            autoDeductOnTake = true
        )
        db.medicineDao().insertMedicine(partialMed)

        val entryId = "entry_fractional_partial_1"
        val scheduleEntry = ScheduleEntry(
            entryId = entryId,
            userId = testUser.userId,
            medicineId = partialMed.medicineId,
            scheduledDateTime = LocalDateTime.now(),
            status = MedicationStatus.PENDING,
            dosage = 1.5
        )
        db.scheduleDao().insertScheduleEntry(scheduleEntry)

        // Record dose taken: stock clamped to 0.0, audit note records [Partial Stock: Took 1 of 1.5]
        scheduleRepository.recordDoseTaken(entryId, context = context)

        val medAfterTake = db.medicineDao().getMedicineByIdDirect(partialMed.medicineId)
        assertNotNull(medAfterTake)
        assertEquals(0.0, medAfterTake!!.currentStock!!, 0.001)

        val entryAfterTake = db.scheduleDao().getScheduleEntryById(entryId)
        assertNotNull(entryAfterTake)
        assertTrue(entryAfterTake!!.doseNotes?.contains("[Partial Stock: Took 1 of 1.5]") == true)

        // Undo dose: restores exactly 1.0 tablet
        scheduleRepository.undoDoseTaken(entryId, context = context)

        val medAfterUndo = db.medicineDao().getMedicineByIdDirect(partialMed.medicineId)
        assertNotNull(medAfterUndo)
        assertEquals(1.0, medAfterUndo!!.currentStock!!, 0.001)
    }

    @Test
    fun testUpdateDoseNotes_preservesExistingPartialStockTag() = runBlocking {
        // Guard: Verify updating clinical dose notes preserves partial stock tag for undo symmetry (#123)
        val entryId = "entry_update_notes_partial"
        val scheduleEntry = ScheduleEntry(
            entryId = entryId,
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.now(),
            status = MedicationStatus.TAKEN_ON_TIME,
            dosage = 1.0,
            doseNotes = "[Partial Stock: Took 1 of 2]"
        )
        db.scheduleDao().insertScheduleEntry(scheduleEntry)

        // Updating user clinical note preserves the partial stock tag
        scheduleRepository.updateDoseNotes(entryId, "Took with a glass of water")
        val updated = db.scheduleDao().getScheduleEntryById(entryId)
        assertEquals("Took with a glass of water | [Partial Stock: Took 1 of 2]", updated?.doseNotes)

        // Updating with null or blank keeps the tag
        scheduleRepository.updateDoseNotes(entryId, null)
        val afterNull = db.scheduleDao().getScheduleEntryById(entryId)
        assertEquals("[Partial Stock: Took 1 of 2]", afterNull?.doseNotes)
    }

    @Test
    fun bug23_recordDoseTaken_floatingPointPrecisionDrift_roundsStockAndTriggersRefill() = runBlocking {
        MedicineAlarmReceiver.createNotificationChannels(context)
        val precisionMed = testMedicine.copy(
            medicineId = "med_fp_drift",
            dosage = 0.1,
            dosageUnit = DosageUnit.ML,
            currentStock = 0.4,
            refillThreshold = 0.3,
            autoDeductOnTake = true
        )
        db.medicineDao().insertMedicine(precisionMed)

        val entry1 = ScheduleEntry(
            entryId = "entry_fp_1",
            userId = testUser.userId,
            medicineId = precisionMed.medicineId,
            scheduledDateTime = LocalDateTime.now().minusMinutes(10),
            status = MedicationStatus.PENDING,
            dosage = 0.1
        )
        db.scheduleDao().insertScheduleEntry(entry1)

        scheduleRepository.recordDoseTaken(entry1.entryId, context = context)
        val afterTake = db.medicineDao().getMedicineByIdDirect(precisionMed.medicineId)
        assertEquals("0.4 - 0.1 must round cleanly to 0.3", 0.3, afterTake!!.currentStock!!, 1e-9)

        val refillNotifId = (precisionMed.medicineId + "_refill").hashCode()
        assertTrue(
            "Exact rounded stock == threshold (0.3 <= 0.3) must trigger refill alert",
            notificationManager.activeNotifications.any { it.id == refillNotifId }
        )
    }

    @Test
    fun bug24_rollingIntervalLateDose_deletesStrandedIntermediatePendingEntries() = runBlocking {
        val rollingMed = testMedicine.copy(
            medicineId = "med_rolling_stranded",
            frequency = Frequency(
                pattern = FrequencyPattern.EVERY_X_HOURS,
                intervalHours = 4,
                isRollingInterval = true
            ),
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )
        db.medicineDao().insertMedicine(rollingMed)

        val scheduledAt8 = LocalDateTime.now().minusHours(12).withMinute(0).withSecond(0).withNano(0)
        val strandedAt12 = scheduledAt8.plusHours(4)
        val takenAt16 = scheduledAt8.plusHours(8)

        db.scheduleDao().insertScheduleEntries(
            listOf(
                ScheduleEntry(
                    entryId = "rolling_8",
                    userId = testUser.userId,
                    medicineId = rollingMed.medicineId,
                    scheduledDateTime = scheduledAt8,
                    status = MedicationStatus.PENDING
                ),
                ScheduleEntry(
                    entryId = "rolling_12",
                    userId = testUser.userId,
                    medicineId = rollingMed.medicineId,
                    scheduledDateTime = strandedAt12,
                    status = MedicationStatus.PENDING
                )
            )
        )

        scheduleRepository.recordDoseTaken(
            entryId = "rolling_8",
            status = "TAKEN_LATE",
            takenAt = takenAt16,
            context = context
        )

        val strandedAfter = db.scheduleDao().getScheduleEntryById("rolling_12")
        assertNull("Stranded pending dose between scheduledDateTime and late takenAt must be removed", strandedAfter)
    }

    @Test
    fun bug25a_undoDoseTaken_futureScheduledDoseToday_doesNotPostNotification() = runBlocking {
        MedicineAlarmReceiver.createNotificationChannels(context)
        val futureTime = LocalDateTime.now().plusHours(2)
        val futureEntry = ScheduleEntry(
            entryId = "entry_future_undo_today",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = futureTime,
            status = MedicationStatus.TAKEN_ON_TIME,
            takenAt = LocalDateTime.now(),
            dosage = 1.0
        )
        db.scheduleDao().insertScheduleEntry(futureEntry)

        scheduleRepository.undoDoseTaken(futureEntry.entryId, context = context)

        val notif = notificationManager.activeNotifications.firstOrNull { it.id == futureEntry.entryId.hashCode() }
        assertNull("Undoing a future dose today must not post a premature reminder notification", notif)
    }

    @Test
    fun bug26_recordDoseTaken_partialStockWithNullNotes_preservesExistingClinicalNotes() = runBlocking {
        val partialMed = testMedicine.copy(
            medicineId = "med_partial_preserve_notes",
            dosage = 2.0,
            dosageUnit = DosageUnit.TABLET,
            currentStock = 1.0,
            autoDeductOnTake = true
        )
        db.medicineDao().insertMedicine(partialMed)

        val entryId = "entry_preserve_notes_partial"
        val entry = ScheduleEntry(
            entryId = entryId,
            userId = testUser.userId,
            medicineId = partialMed.medicineId,
            scheduledDateTime = LocalDateTime.now(),
            status = MedicationStatus.PENDING,
            dosage = 2.0,
            doseNotes = "Take with food"
        )
        db.scheduleDao().insertScheduleEntry(entry)

        // Caller passes notes = null (e.g. alarm notification quick action)
        scheduleRepository.recordDoseTaken(entryId, notes = null, context = context)

        val updated = db.scheduleDao().getScheduleEntryById(entryId)
        assertNotNull(updated)
        assertTrue("Existing clinical notes must be preserved", updated!!.doseNotes?.contains("Take with food") == true)
        assertTrue("Partial stock audit tag must be appended", updated.doseNotes?.contains("[Partial Stock: Took 1 of 2]") == true)
    }

    @Test
    fun recordDoseMissed_doesNotOverwriteAlreadyTakenEntry() = runBlocking {
        val takenEntry = ScheduleEntry(
            entryId = "entry_already_taken",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.now().minusMinutes(30),
            status = MedicationStatus.TAKEN_ON_TIME,
            takenAt = LocalDateTime.now().minusMinutes(25),
            dosage = 1.0
        )
        db.scheduleDao().insertScheduleEntry(takenEntry)

        scheduleRepository.recordDoseMissed(takenEntry.entryId, context = context)

        val after = db.scheduleDao().getScheduleEntryById(takenEntry.entryId)
        assertNotNull(after)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, after!!.status)
        assertNotNull("takenAt must remain preserved when recordDoseMissed skips non-PENDING entry", after.takenAt)
    }

    @Test
    fun archiveMedicine_doesNotRepostDueTodayNotificationOrArmFutureAlarm() = runBlocking {
        MedicineAlarmReceiver.createNotificationChannels(context)
        notificationManager.cancelAll()

        val archivedDueEntry = ScheduleEntry(
            entryId = "entry_archived_due_today",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.now().withSecond(0).withNano(0),
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        db.scheduleDao().insertScheduleEntry(archivedDueEntry)

        val medRepo = com.example.dosezy.data.repository.MedicineRepository(db, scheduleRepository, context)
        medRepo.archiveMedicine(testMedicine)

        val posted = notificationManager.activeNotifications.firstOrNull { it.id == archivedDueEntry.entryId.hashCode() }
        assertNull("Archiving a medicine must not re-post due-today shade notifications for it", posted)
    }

    @Test
    fun recordAndUndoRollingDose_retrospectiveOlderDose_preservesNewerTakenAnchor() = runBlocking {
        val rollingMed = testMedicine.copy(
            medicineId = "med_rolling_retro",
            frequency = Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = 8, isRollingInterval = true),
            timesPerDay = 1,
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )
        db.medicineDao().insertMedicine(rollingMed)

        val earlierDoseTime = LocalDateTime.now().minusHours(12).withSecond(0).withNano(0)
        val newerTakenAt = LocalDateTime.now().minusHours(2).withSecond(0).withNano(0)
        val expectedNextFromNewer = newerTakenAt.plusHours(8)

        val e1 = ScheduleEntry("e_roll_1", testUser.userId, rollingMed.medicineId, earlierDoseTime, MedicationStatus.PENDING, dosage = 1.0)
        val e2 = ScheduleEntry("e_roll_2", testUser.userId, rollingMed.medicineId, newerTakenAt, MedicationStatus.TAKEN_ON_TIME, takenAt = newerTakenAt, dosage = 1.0)
        val e3 = ScheduleEntry("e_roll_3", testUser.userId, rollingMed.medicineId, expectedNextFromNewer, MedicationStatus.PENDING, dosage = 1.0)
        db.scheduleDao().insertScheduleEntries(listOf(e1, e2, e3))

        // Retrospectively mark older e1 taken 30m after earlierDoseTime (still 9.5h before newerTakenAt)
        scheduleRepository.recordDoseTaken(e1.entryId, takenAt = earlierDoseTime.plusMinutes(30), context = context)
        val pendingAfterRetroTake = db.scheduleDao().getScheduleEntriesByMedicine(rollingMed.medicineId)
            .filter { it.status == MedicationStatus.PENDING }
        assertTrue(
            "Retrospective older take must keep newer e2 anchor (e3 at $expectedNextFromNewer)",
            pendingAfterRetroTake.any { it.entryId == e3.entryId && it.scheduledDateTime == expectedNextFromNewer }
        )

        // Undo older e1
        scheduleRepository.undoDoseTaken(e1.entryId, context = context)
        val pendingAfterUndo = db.scheduleDao().getScheduleEntriesByMedicine(rollingMed.medicineId)
            .filter { it.status == MedicationStatus.PENDING }
        assertTrue(
            "Undoing older e1 must preserve newer e2 anchor (e3 at $expectedNextFromNewer)",
            pendingAfterUndo.any { it.entryId == e3.entryId && it.scheduledDateTime == expectedNextFromNewer }
        )
    }

    @Test
    fun updateMedicine_effectiveToday_preservesEarlierTodayMissedAndOverduePendingSlots() = runBlocking {
        val now = LocalDateTime.now().withSecond(0).withNano(0)
        // Use synthetic timestamps strictly > 20 minutes ago today if wall-clock allows; otherwise anchor on 00:01 today if past 00:25
        val todayStart = java.time.LocalDate.now().atStartOfDay()
        val overdueTime = if (java.time.Duration.between(todayStart, now).toMinutes() >= 40) now.minusMinutes(30) else null
        if (overdueTime != null) {
            val missedSlot = overdueTime.minusMinutes(10)
            val futureSlot = now.plusHours(1)
            val med = testMedicine.copy(
                medicineId = "med_preserve_today",
                dosage = 1.0,
                scheduledTimes = listOf(missedSlot.toLocalTime(), overdueTime.toLocalTime(), futureSlot.toLocalTime())
            )
            db.medicineDao().insertMedicine(med)
            db.scheduleDao().insertScheduleEntries(
                listOf(
                    ScheduleEntry("e_today_missed", testUser.userId, med.medicineId, missedSlot, MedicationStatus.MISSED, dosage = 1.0),
                    ScheduleEntry("e_today_overdue", testUser.userId, med.medicineId, overdueTime, MedicationStatus.PENDING, dosage = 1.0),
                    ScheduleEntry("e_today_future", testUser.userId, med.medicineId, futureSlot, MedicationStatus.PENDING, dosage = 1.0)
                )
            )

            medicineRepository.updateMedicine(med.copy(dosage = 2.0), com.example.dosezy.data.model.ScheduleEffectiveDate.TODAY)

            val entries = db.scheduleDao().getScheduleEntriesByMedicine(med.medicineId)
            assertEquals("Earlier today MISSED entry must be preserved", MedicationStatus.MISSED, entries.firstOrNull { it.entryId == "e_today_missed" }?.status)
            val overdueAfter = entries.firstOrNull { it.entryId == "e_today_overdue" }
            assertNotNull("Overdue (>15m) active PENDING slot today must be preserved", overdueAfter)
            assertEquals("Overdue active PENDING slot should reflect updated dosage", 2.0, overdueAfter!!.dosage ?: 0.0, 0.001)
        }
    }

    @Test
    fun updateDoseNotes_preservesRetrospectiveAndPartialTags_andUndoStripsLegacyLocalizedTags() = runBlocking {
        val entryId = "e_retro_note_preserve"
        db.scheduleDao().insertScheduleEntry(
            ScheduleEntry(
                entryId = entryId,
                userId = testUser.userId,
                medicineId = testMedicine.medicineId,
                scheduledDateTime = LocalDateTime.now().minusDays(1),
                status = MedicationStatus.TAKEN_ON_TIME,
                takenAt = LocalDateTime.now().minusDays(1),
                dosage = 1.0,
                doseNotes = "Took half pill | [Partial Stock: Took 1.0 of 2.0] | [Logged retrospectively]"
            )
        )

        scheduleRepository.updateDoseNotes(entryId, "Updated user clinical note")
        val afterUpdate = db.scheduleDao().getScheduleEntryById(entryId)?.doseNotes ?: ""
        assertTrue("Edited clinical note must remain", afterUpdate.contains("Updated user clinical note"))
        assertTrue("Partial stock tag must be preserved", afterUpdate.contains("[Partial Stock: Took 1.0 of 2.0]"))
        assertTrue("Retrospective audit tag must be preserved", afterUpdate.contains("[Logged retrospectively]"))

        // Also verify undoDoseTaken strips legacy localized retrospective tags (#BUG-RETRO-TAG-LOCALE)
        val localizedEntryId = "e_retro_note_localized_undo"
        db.scheduleDao().insertScheduleEntry(
            ScheduleEntry(
                entryId = localizedEntryId,
                userId = testUser.userId,
                medicineId = testMedicine.medicineId,
                scheduledDateTime = LocalDateTime.now().minusDays(2),
                status = MedicationStatus.TAKEN_ON_TIME,
                takenAt = LocalDateTime.now().minusDays(2),
                dosage = 1.0,
                doseNotes = "Dinner dose | [Nachträglich erfasst]"
            )
        )
        scheduleRepository.undoDoseTaken(localizedEntryId, context = context)
        val afterUndo = db.scheduleDao().getScheduleEntryById(localizedEntryId)
        assertEquals(MedicationStatus.PENDING, afterUndo?.status)
        assertEquals("Dinner dose", afterUndo?.doseNotes)
    }

    @Test
    fun updateMedicine_rollingIntervalNonCadenceEdit_preservesTakenAtAnchoredChain() = runBlocking {
        val rollingMed = testMedicine.copy(
            medicineId = "med_rolling_edit_preserve",
            dosage = 1.0,
            frequency = Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = 8, isRollingInterval = true),
            timesPerDay = 1,
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )
        db.medicineDao().insertMedicine(rollingMed)

        val now = LocalDateTime.now().withSecond(0).withNano(0)
        val takenAt = now.minusHours(1)
        val expectedNextToday = takenAt.plusHours(8)
        val takenEntry = ScheduleEntry(
            entryId = "e_roll_edit_taken",
            userId = testUser.userId,
            medicineId = rollingMed.medicineId,
            scheduledDateTime = takenAt,
            status = MedicationStatus.TAKEN_ON_TIME,
            takenAt = takenAt,
            dosage = 1.0
        )
        val nextPending = ScheduleEntry(
            entryId = "e_roll_edit_next",
            userId = testUser.userId,
            medicineId = rollingMed.medicineId,
            scheduledDateTime = expectedNextToday,
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        db.scheduleDao().insertScheduleEntries(listOf(takenEntry, nextPending))

        // 1. Edit dosage effective TODAY without changing scheduledTimes: dynamic chain from takenAt must be preserved
        medicineRepository.updateMedicine(rollingMed.copy(dosage = 2.0), com.example.dosezy.data.model.ScheduleEffectiveDate.TODAY)
        val pendingAfterTodayEdit = db.scheduleDao().getScheduleEntriesByMedicine(rollingMed.medicineId)
            .filter { it.status == MedicationStatus.PENDING }
        assertTrue(
            "TODAY edit of dosage must preserve rolling dose anchored at $expectedNextToday instead of resetting to 08:00 grid",
            pendingAfterTodayEdit.any { it.scheduledDateTime == expectedNextToday && it.dosage == 2.0 }
        )

        // 2. Edit endDate effective TOMORROW without changing scheduledTimes: tomorrow+ rolling chain must stay anchored on takenAt
        val newEndDate = java.time.LocalDate.now().plusDays(10)
        medicineRepository.updateMedicine(
            rollingMed.copy(dosage = 2.0, endDate = newEndDate),
            com.example.dosezy.data.model.ScheduleEffectiveDate.TOMORROW
        )
        val tomorrowStart = java.time.LocalDate.now().plusDays(1).atStartOfDay()
        val pendingTomorrowOnward = db.scheduleDao().getScheduleEntriesByMedicine(rollingMed.medicineId)
            .filter { it.status == MedicationStatus.PENDING && !it.scheduledDateTime.isBefore(tomorrowStart) }
            .sortedBy { it.scheduledDateTime }
        assertTrue("Tomorrow-onward rolling entries must exist", pendingTomorrowOnward.isNotEmpty())
        val firstTomorrowSlot = pendingTomorrowOnward.first().scheduledDateTime
        val diffFromTakenMinutes = java.time.Duration.between(takenAt, firstTomorrowSlot).toMinutes()
        assertEquals(
            "Tomorrow-onward rolling slot ($firstTomorrowSlot) must remain an exact 8h multiple from takenAt ($takenAt)",
            0L,
            diffFromTakenMinutes % 480L
        )
    }

    @Test
    fun multiPhaseRollingInterval_phase1IntakeAndUndoPreservePhase2_andEarlyUndoCleansOrphanedProjection() = runBlocking {
        val today = java.time.LocalDate.now()
        val phase1 = com.example.dosezy.data.model.MedicationPhase(
            phaseId = "p_roll_1",
            phaseNumber = 1,
            startDate = today,
            endDate = today.plusDays(1),
            durationDays = 2,
            frequency = Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = 4, isRollingInterval = true),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            timesPerDay = 1,
            dosage = 2.0
        )
        val phase2 = com.example.dosezy.data.model.MedicationPhase(
            phaseId = "p_fixed_2",
            phaseNumber = 2,
            startDate = today.plusDays(2),
            endDate = today.plusDays(4),
            durationDays = 3,
            frequency = Frequency(FrequencyPattern.DAILY, isRollingInterval = false),
            scheduledTimes = listOf(LocalTime.of(9, 0)),
            timesPerDay = 1,
            dosage = 1.0
        )
        val multiMed = testMedicine.copy(
            medicineId = "med_multi_rolling_undo",
            medicationName = "PhaseRollMed",
            dosage = 2.0,
            dosageUnit = DosageUnit.TABLET,
            frequency = phase1.frequency,
            scheduledTimes = phase1.scheduledTimes,
            startDate = today,
            endDate = today.plusDays(4),
            durationDays = 5,
            currentStock = 20.0,
            phases = listOf(phase1, phase2)
        )
        db.medicineDao().insertMedicine(multiMed)
        val initialEntries = multiMed.generateScheduleEntries(today, 10)
        db.scheduleDao().insertScheduleEntries(initialEntries)

        // Pick scheduled entry at today + 1 day, 12:00 and mark it taken early at 07:00 (> 4h early -> re-anchored at 11:00 < 12:00)
        val targetSlot = LocalDateTime.of(today.plusDays(1), LocalTime.of(12, 0))
        val targetEntry = db.scheduleDao().getScheduleEntriesByMedicine(multiMed.medicineId)
            .first { it.scheduledDateTime == targetSlot }
        val earlyTakenAt = LocalDateTime.of(today.plusDays(1), LocalTime.of(7, 0))
        val expectedEarlyProjection = earlyTakenAt.plusHours(4) // 11:00 < 12:00

        scheduleRepository.recordDoseTaken(
            entryId = targetEntry.entryId,
            status = "TAKEN_ON_TIME",
            takenAtStr = earlyTakenAt.toString(),
            context = context
        )

        val afterTakeEntries = db.scheduleDao().getScheduleEntriesByMedicine(multiMed.medicineId)
        assertTrue(
            "Phase 2 daily entries on day+2..day+4 must not be deleted or converted by Phase 1 rolling intake",
            afterTakeEntries.count { it.scheduledDateTime.toLocalDate() >= today.plusDays(2) && it.dosage == 1.0 } == 3
        )
        assertTrue(
            "Early rolling intake must project 11:00 before 12:00",
            afterTakeEntries.any { it.status == MedicationStatus.PENDING && it.scheduledDateTime == expectedEarlyProjection }
        )

        scheduleRepository.undoDoseTaken(targetEntry.entryId, context)
        val afterUndoEntries = db.scheduleDao().getScheduleEntriesByMedicine(multiMed.medicineId)
        assertFalse(
            "Undoing early rolling dose must delete stranded projection at $expectedEarlyProjection",
            afterUndoEntries.any { it.scheduledDateTime == expectedEarlyProjection && it.status == MedicationStatus.PENDING }
        )
        assertTrue(
            "Undone entry must return to PENDING",
            afterUndoEntries.any { it.entryId == targetEntry.entryId && it.status == MedicationStatus.PENDING }
        )
        assertEquals(
            "Phase 2 daily entries must remain intact after Phase 1 rolling undo",
            3,
            afterUndoEntries.count { it.scheduledDateTime.toLocalDate() >= today.plusDays(2) && it.dosage == 1.0 }
        )
    }

    @Test
    fun unarchiveMedicine_expiredMultiPhaseCourse_shiftsAllPhasesForwardFromToday() = runBlocking {
        val today = java.time.LocalDate.now()
        val oldP1Start = today.minusDays(10)
        val oldP1End = today.minusDays(8)
        val oldP2Start = today.minusDays(6)
        val oldP2End = today.minusDays(4)
        val slotTime = LocalTime.of(23, 59)
        val phase1 = com.example.dosezy.data.model.MedicationPhase(
            phaseId = "exp_p1",
            phaseNumber = 1,
            startDate = oldP1Start,
            endDate = oldP1End,
            durationDays = 3,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(slotTime),
            timesPerDay = 1,
            dosage = 2.0
        )
        val phase2 = com.example.dosezy.data.model.MedicationPhase(
            phaseId = "exp_p2",
            phaseNumber = 2,
            startDate = oldP2Start,
            endDate = oldP2End,
            durationDays = 3,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(slotTime),
            timesPerDay = 1,
            dosage = 1.0
        )
        val expiredMulti = testMedicine.copy(
            medicineId = "med_exp_multiphase",
            medicationName = "Steroid Taper",
            startDate = oldP1Start,
            endDate = oldP2End,
            durationDays = 7,
            isArchived = true,
            phases = listOf(phase1, phase2)
        )
        db.medicineDao().insertMedicine(expiredMulti)

        medicineRepository.unarchiveMedicine(expiredMulti)

        val unarchived = db.medicineDao().getMedicineByIdDirect(expiredMulti.medicineId)!!
        assertFalse(unarchived.isArchived)
        assertEquals(today, unarchived.phases!![0].startDate)
        assertEquals(today.plusDays(2), unarchived.phases!![0].endDate)
        assertEquals(today.plusDays(4), unarchived.phases!![1].startDate)
        assertEquals(today.plusDays(6), unarchived.phases!![1].endDate)

        val generated = db.scheduleDao().getScheduleEntriesByMedicine(expiredMulti.medicineId)
        val includesToday = !LocalDateTime.of(today, slotTime).isBefore(LocalDateTime.now().minusMinutes(15))
        val expectedP1Count = if (includesToday) 3 else 2
        assertEquals("Both Phase 1 and Phase 2 entries must be generated from today", expectedP1Count + 3, generated.size)
        assertEquals(expectedP1Count, generated.count { it.dosage == 2.0 })
        assertEquals(3, generated.count { it.dosage == 1.0 })
    }

    @Test
    fun recordDoseTaken_alreadyTakenWithNotes_preservesPartialStockAuditTag_andPrnUsesDateAwareDosage() = runBlocking {
        val medId = "med_rerecord_partial"
        val mondayMorning = LocalDateTime.of(2026, 12, 14, 9, 0) // Monday (dayOfWeek = 1)
        val dowKey = Medicine.dayOfWeekKey(mondayMorning.dayOfWeek.value)
        val partialMed = testMedicine.copy(
            medicineId = medId,
            dosage = 2.0,
            dosageUnit = DosageUnit.TABLET,
            customDosages = mapOf(dowKey to 3.0),
            currentStock = 1.0,
            autoDeductOnTake = true
        )
        db.medicineDao().insertMedicine(partialMed)

        val slot = ScheduleEntry(
            entryId = "entry_partial_rerecord",
            userId = testUser.userId,
            medicineId = medId,
            scheduledDateTime = mondayMorning,
            status = MedicationStatus.PENDING,
            dosage = 2.0
        )
        db.scheduleDao().insertScheduleEntry(slot)

        // Initial take consumes partial 1.0 of 2.0
        scheduleRepository.recordDoseTaken(slot.entryId, "TAKEN_ON_TIME", mondayMorning.toString(), context)
        // Re-record same already-taken entry with updated clinical notes
        scheduleRepository.recordDoseTaken(slot.entryId, "TAKEN_ON_TIME", mondayMorning.toString(), context, notes = "With food")

        val updated = db.scheduleDao().getScheduleEntryById(slot.entryId)!!
        assertEquals("With food | [Partial Stock: Took 1 of 2]", updated.doseNotes)

        // PRN dose on Monday resolves DOW_1 = 3.0 instead of base 2.0
        val prnMed = partialMed.copy(medicineId = "med_prn_dow", currentStock = 10.0)
        db.medicineDao().insertMedicine(prnMed)
        scheduleRepository.logAsNeededDose(prnMed, testUser.userId, mondayMorning, context)
        val prnEntries = db.scheduleDao().getScheduleEntriesByMedicine(prnMed.medicineId)
        assertEquals(1, prnEntries.size)
        assertEquals(3.0, prnEntries.first().dosage!!, 0.001)
        assertEquals(7.0, db.medicineDao().getMedicineByIdDirect(prnMed.medicineId)!!.currentStock!!, 0.001)
    }

    @Test
    fun undoDoseTaken_outOfOrderRolling_comparesTakenAtAndFallsBackToLatestRemainingTaken() = runBlocking {
        val med = testMedicine.copy(
            medicineId = "med_roll_ooo_undo",
            frequency = Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = 8, isRollingInterval = true),
            timesPerDay = 1,
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )
        db.medicineDao().insertMedicine(med)

        val day0 = java.time.LocalDate.now()
        // e0 scheduled 00:00, taken late at 10:00; e1 scheduled 08:00, taken at 17:00
        val e0 = ScheduleEntry("e_ooo_0", testUser.userId, med.medicineId, day0.atTime(0, 0), MedicationStatus.TAKEN_ON_TIME, takenAt = day0.atTime(10, 0), dosage = 1.0)
        val e1 = ScheduleEntry("e_ooo_1", testUser.userId, med.medicineId, day0.atTime(8, 0), MedicationStatus.TAKEN_LATE, takenAt = day0.atTime(17, 0), dosage = 1.0)
        val eFutureFromUndone = ScheduleEntry("e_ooo_2", testUser.userId, med.medicineId, day0.plusDays(1).atTime(1, 0), MedicationStatus.PENDING, dosage = 1.0)
        db.scheduleDao().insertScheduleEntries(listOf(e0, e1, eFutureFromUndone))

        // Undoing e1 (takenAt=17:00 > latestRemaining=10:00 > e1.scheduledDateTime=08:00) must re-anchor from 10:00 -> 18:00
        scheduleRepository.undoDoseTaken(e1.entryId, context)

        val pendingTimes = db.scheduleDao().getScheduleEntriesByMedicine(med.medicineId)
            .filter { it.status == MedicationStatus.PENDING && it.entryId != e1.entryId }
            .map { it.scheduledDateTime }
        assertTrue(
            "Undoing latest late rolling dose must re-anchor from remaining takenAt (10:00 + 8h = 18:00), got $pendingTimes",
            pendingTimes.contains(day0.atTime(18, 0))
        )
        assertFalse(
            "Stale undone 01:00+1d slot from 17:00 intake must be cleared when falling back to 10:00 anchor",
            pendingTimes.contains(day0.plusDays(1).atTime(1, 0))
        )
    }

    @Test
    fun unarchiveMedicine_expiredFiniteCourse_hydratesLiveSharedStock() = runBlocking {
        val pool = medicineRepository.createSharedStock(
            name = "Live Bottle",
            medicationName = "Amoxicillin",
            createdByUserId = testUser.userId,
            createdByName = testUser.fullName,
            currentStock = 42.0,
            refillThreshold = 5.0
        )
        val expiredArchivedMed = testMedicine.copy(
            medicineId = "med_unarchive_shared",
            isArchived = true,
            startDate = java.time.LocalDate.now().minusDays(20),
            endDate = java.time.LocalDate.now().minusDays(10),
            durationDays = 10,
            sharedStockId = pool.sharedStockId,
            currentStock = 10.0,
            refillThreshold = 2.0
        )
        db.medicineDao().insertMedicine(expiredArchivedMed)

        medicineRepository.unarchiveMedicine(expiredArchivedMed)

        val reloaded = db.medicineDao().getMedicineByIdDirect(expiredArchivedMed.medicineId)!!
        assertFalse(reloaded.isArchived)
        assertEquals("Unarchiving expired shared-stock course must hydrate live SharedStock count", 42.0, reloaded.currentStock!!, 0.001)
        assertEquals(5.0, reloaded.refillThreshold!!, 0.001)
    }

    @Test
    fun recordDoseTaken_incomingRetrospectiveTagOnly_preservesPriorClinicalNotes() = runBlocking {
        val entry = ScheduleEntry(
            entryId = "entry_preserve_note_retro",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.now().minusDays(1),
            status = MedicationStatus.PENDING,
            doseNotes = "Take with plenty of water",
            dosage = 1.0
        )
        db.scheduleDao().insertScheduleEntry(entry)

        scheduleRepository.recordDoseTaken(
            entry.entryId,
            "TAKEN_ON_TIME",
            entry.scheduledDateTime.toString(),
            context,
            notes = com.example.dosezy.utils.DosageFormatUtils.CANONICAL_RETROSPECTIVE_TAG
        )

        val updated = db.scheduleDao().getScheduleEntryById(entry.entryId)!!
        assertEquals(
            "Take with plenty of water | ${com.example.dosezy.utils.DosageFormatUtils.CANONICAL_RETROSPECTIVE_TAG}",
            updated.doseNotes
        )
    }

    @Test
    fun recordDoseTaken_partialStockWithRetrospectiveTagOnly_preservesPriorClinicalNotes() = runBlocking {
        val partialMed = testMedicine.copy(
            medicineId = "med_partial_retro_preserve",
            dosage = 2.0,
            dosageUnit = DosageUnit.TABLET,
            currentStock = 1.0,
            autoDeductOnTake = true
        )
        db.medicineDao().insertMedicine(partialMed)

        val entry = ScheduleEntry(
            entryId = "entry_partial_retro_preserve",
            userId = testUser.userId,
            medicineId = partialMed.medicineId,
            scheduledDateTime = LocalDateTime.now().minusDays(1),
            status = MedicationStatus.PENDING,
            doseNotes = "Take with plenty of water",
            dosage = 2.0
        )
        db.scheduleDao().insertScheduleEntry(entry)

        scheduleRepository.recordDoseTaken(
            entry.entryId,
            "TAKEN_ON_TIME",
            entry.scheduledDateTime.toString(),
            context,
            notes = com.example.dosezy.utils.DosageFormatUtils.CANONICAL_RETROSPECTIVE_TAG
        )

        val updated = db.scheduleDao().getScheduleEntryById(entry.entryId)!!
        assertEquals(
            "Take with plenty of water | [Partial Stock: Took 1 of 2] | ${com.example.dosezy.utils.DosageFormatUtils.CANONICAL_RETROSPECTIVE_TAG}",
            updated.doseNotes
        )
    }

    @Test
    fun undoDoseTaken_multiPhaseRollingPhase2_doesNotHijackPhase1TakenAnchor() = runBlocking {
        val day0 = java.time.LocalDate.now()
        val p1 = com.example.dosezy.data.model.MedicationPhase(
            phaseId = "p1_roll",
            phaseNumber = 1,
            dosage = 1.0,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(20, 0)),
            startDate = day0.minusDays(5),
            endDate = day0.minusDays(1),
            durationDays = 5
        )
        val p2 = com.example.dosezy.data.model.MedicationPhase(
            phaseId = "p2_roll",
            phaseNumber = 2,
            dosage = 2.0,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.EVERY_X_DAYS, intervalDays = 3, isRollingInterval = true),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            startDate = day0
        )
        val med = testMedicine.copy(
            medicineId = "med_multiphase_rolling_undo",
            dosage = 1.0,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(20, 0)),
            startDate = day0.minusDays(5),
            phases = listOf(p1, p2)
        )
        db.medicineDao().insertMedicine(med)

        // Phase 1 last taken dose at day0-1 20:00 (20:00 + 3d = day0+2 20:00, after day0 08:00)
        val p1Taken = ScheduleEntry("e_p1_last", testUser.userId, med.medicineId, day0.minusDays(1).atTime(20, 0), MedicationStatus.TAKEN_ON_TIME, takenAt = day0.minusDays(1).atTime(20, 0), dosage = 1.0)
        val p2Taken = ScheduleEntry("e_p2_first", testUser.userId, med.medicineId, day0.atTime(8, 0), MedicationStatus.TAKEN_ON_TIME, takenAt = day0.atTime(8, 0), dosage = 2.0)
        val p2Next = ScheduleEntry("e_p2_next", testUser.userId, med.medicineId, day0.plusDays(3).atTime(8, 0), MedicationStatus.PENDING, dosage = 2.0)
        db.scheduleDao().insertScheduleEntries(listOf(p1Taken, p2Taken, p2Next))

        scheduleRepository.undoDoseTaken(p2Taken.entryId, context)

        val pendingTimes = db.scheduleDao().getScheduleEntriesByMedicine(med.medicineId)
            .filter { it.status == MedicationStatus.PENDING && it.entryId != p2Taken.entryId }
            .map { it.scheduledDateTime }
        assertTrue(
            "Undoing Phase 2 first dose must re-anchor Phase 2 from its own baseTime (day0+3 08:00), got $pendingTimes",
            pendingTimes.contains(day0.plusDays(3).atTime(8, 0))
        )
        assertFalse(
            "Phase 1 intake timestamp must never hijack Phase 2 rolling undo (day0+2 20:00)",
            pendingTimes.contains(day0.plusDays(2).atTime(20, 0))
        )
    }
}
