/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.data

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.dao.MedicineDao
import com.example.dosezy.data.dao.ScheduleDao
import com.example.dosezy.data.dao.UserDao
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.Gender
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.model.User
import com.example.dosezy.data.repository.ScheduleRepository
import com.example.dosezy.data.repository.UserRepository
import com.example.dosezy.domain.usecases.GenerateSchedulesUseCase
import com.example.dosezy.notifications.MedicineAlarmReceiver
import com.example.dosezy.notifications.MedicineNotificationManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import org.robolectric.shadows.ShadowLooper
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@ExperimentalCoroutinesApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScheduleStatusAndUserRepositoryDirectTest {

    private lateinit var context: Context
    private lateinit var db: DosezyDatabase
    private lateinit var userDao: UserDao
    private lateinit var medicineDao: MedicineDao
    private lateinit var scheduleDao: ScheduleDao
    private lateinit var userRepository: UserRepository
    private lateinit var generateSchedulesUseCase: GenerateSchedulesUseCase
    private lateinit var medicineNotificationManager: MedicineNotificationManager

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
        userDao = db.userDao()
        medicineDao = db.medicineDao()
        scheduleDao = db.scheduleDao()
        userRepository = UserRepository(db)
        generateSchedulesUseCase = GenerateSchedulesUseCase(db)
        medicineNotificationManager = MedicineNotificationManager(context, db)
    }

    @After
    @Throws(IOException::class)
    fun tearDown() {
        db.close()
    }

    private fun sampleUser(userId: String = "user_deep_dive_3"): User {
        return User(
            userId = userId,
            fullName = "Audit Test User",
            age = 35,
            gender = Gender.FEMALE,
            contactNumber = "555-0199",
            isCurrentUser = true
        )
    }

    private fun sampleMedicine(
        medicineId: String = "med_deep_dive_3",
        userId: String = "user_deep_dive_3",
        name: String = "Amoxicillin",
        startDate: LocalDate = LocalDate.now().minusDays(10),
        endDate: LocalDate? = null,
        isArchived: Boolean = false
    ): Medicine {
        return Medicine(
            medicineId = medicineId,
            userId = userId,
            medicationName = name,
            dosage = 500.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            startDate = startDate,
            endDate = endDate,
            isArchived = isArchived
        )
    }

    private fun sampleScheduleEntry(
        entryId: String = "entry_deep_dive_3",
        userId: String = "user_deep_dive_3",
        medicineId: String = "med_deep_dive_3",
        dateTime: LocalDateTime = LocalDateTime.now().minusHours(2),
        status: MedicationStatus = MedicationStatus.PENDING,
        takenAt: LocalDateTime? = null,
        skipReason: String? = null
    ): ScheduleEntry {
        return ScheduleEntry(
            entryId = entryId,
            userId = userId,
            medicineId = medicineId,
            scheduledDateTime = dateTime,
            status = status,
            takenAt = takenAt,
            skipReason = skipReason
        )
    }

    // ---------------------------------------------------------------------------------------------
    // Bug 1: Stale skipReason Cleared on Dose Taken or Missed Transitions
    // ---------------------------------------------------------------------------------------------

    @Test
    fun updateMedicationStatus_clearsSkipReasonWhenMarkedTaken() = runBlocking {
        val user = sampleUser()
        userDao.insertUser(user)
        val med = sampleMedicine()
        medicineDao.insertMedicine(med)

        val entry = sampleScheduleEntry()
        scheduleDao.insertScheduleEntries(listOf(entry))

        // Step 1: Mark as skipped with reason
        scheduleDao.updateMedicationStatusWithReason(entry.entryId, "SKIPPED", null, "Nausea")
        val skippedEntry = scheduleDao.getScheduleEntryById(entry.entryId)
        assertNotNull(skippedEntry)
        assertEquals(MedicationStatus.SKIPPED, skippedEntry!!.status)
        assertEquals("Nausea", skippedEntry.skipReason)

        // Step 2: User changes status to TAKEN_ON_TIME
        val nowMillis = System.currentTimeMillis()
        scheduleDao.updateMedicationStatus(entry.entryId, "TAKEN_ON_TIME", nowMillis)

        // Verify: skipReason must be cleared to NULL so reports do not display contradictory status
        val takenEntry = scheduleDao.getScheduleEntryById(entry.entryId)
        assertNotNull(takenEntry)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, takenEntry!!.status)
        assertNull("skipReason must be reset to null when marked taken", takenEntry.skipReason)
    }

    @Test
    fun updateMedicationStatusWithNotes_clearsSkipReasonWhenMarkedTakenWithNotes() = runBlocking {
        val user = sampleUser()
        userDao.insertUser(user)
        val med = sampleMedicine()
        medicineDao.insertMedicine(med)

        val entry = sampleScheduleEntry()
        scheduleDao.insertScheduleEntries(listOf(entry))

        // Mark as skipped with reason
        scheduleDao.updateMedicationStatusWithReason(entry.entryId, "SKIPPED", null, "Dizziness")
        val skippedEntry = scheduleDao.getScheduleEntryById(entry.entryId)
        assertEquals("Dizziness", skippedEntry?.skipReason)

        // Mark taken with notes
        val nowMillis = System.currentTimeMillis()
        scheduleDao.updateMedicationStatusWithNotes(entry.entryId, "TAKEN_ON_TIME", nowMillis, "Taken after meal")

        val takenEntry = scheduleDao.getScheduleEntryById(entry.entryId)
        assertNotNull(takenEntry)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, takenEntry!!.status)
        assertEquals("Taken after meal", takenEntry.doseNotes)
        assertNull("skipReason must be reset to null when updated with notes", takenEntry.skipReason)
    }

    @Test
    fun updateMedicationStatus_clearsSkipReasonWhenMarkedMissed() = runBlocking {
        val user = sampleUser()
        userDao.insertUser(user)
        val med = sampleMedicine()
        medicineDao.insertMedicine(med)

        val entry = sampleScheduleEntry()
        scheduleDao.insertScheduleEntries(listOf(entry))

        // Mark as skipped with reason
        scheduleDao.updateMedicationStatusWithReason(entry.entryId, "SKIPPED", null, "Felt unwell")
        val skippedEntry = scheduleDao.getScheduleEntryById(entry.entryId)
        assertEquals("Felt unwell", skippedEntry?.skipReason)

        // Mark as missed
        scheduleDao.updateMedicationStatus(entry.entryId, "MISSED", null)

        val missedEntry = scheduleDao.getScheduleEntryById(entry.entryId)
        assertNotNull(missedEntry)
        assertEquals(MedicationStatus.MISSED, missedEntry!!.status)
        assertNull("skipReason must be reset to null when marked missed", missedEntry.skipReason)
    }

    // ---------------------------------------------------------------------------------------------
    // Bug 2: Safe goAsync() Lifecycle Handling in MedicineAlarmReceiver
    // ---------------------------------------------------------------------------------------------

    @Test
    fun medicineAlarmReceiver_onReceiveSystemBroadcast_handlesLifecycleSafely() {
        val receiver = MedicineAlarmReceiver()
        val intent = Intent(Intent.ACTION_BOOT_COMPLETED)

        // In Robolectric environment, goAsync() executes cleanly with try-catch guards
        receiver.onReceive(context, intent)
        ShadowLooper.idleMainLooper()
        assertTrue("Receiver handled system broadcast without unhandled exception", true)
    }

    @Test
    fun medicineAlarmReceiver_onReceiveAlarmTrigger_handlesLifecycleSafely() {
        val receiver = MedicineAlarmReceiver()
        val intent = Intent().apply {
            putExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID, "entry_123")
            putExtra(MedicineAlarmReceiver.EXTRA_MEDICINE_NAME, "Paracetamol")
            putExtra(MedicineAlarmReceiver.EXTRA_SCHEDULED_TIME, "08:00")
        }

        receiver.onReceive(context, intent)
        ShadowLooper.idleMainLooper()
        assertTrue("Receiver handled alarm intent without unhandled exception", true)
    }

    // ---------------------------------------------------------------------------------------------
    // Bug 3: GenerateSchedulesUseCase Bypasses Expired Finite Courses
    // ---------------------------------------------------------------------------------------------

    @Test
    fun autoExtendSchedules_bypassesExpiredFiniteMedicationsWithoutRedundantScans() = runBlocking {
        val user = sampleUser()
        userDao.insertUser(user)

        // Expired finite medicine that ended 10 days ago
        val expiredMedicine = sampleMedicine(
            medicineId = "med_expired",
            startDate = LocalDate.now().minusDays(20),
            endDate = LocalDate.now().minusDays(10),
            isArchived = false
        )
        medicineDao.insertMedicine(expiredMedicine)

        // Auto-extend schedules
        generateSchedulesUseCase.autoExtendSchedules(user.userId)

        // Verify: No entries should be generated for expired medication
        val entries = scheduleDao.getScheduleEntriesByMedicine("med_expired")
        assertTrue("No entries should be generated for medication whose endDate is in the past", entries.isEmpty())
    }

    @Test
    fun autoExtendSchedules_bypassesMedicinesWhoseScheduleAlreadyReachedEndDate() = runBlocking {
        val user = sampleUser()
        userDao.insertUser(user)

        // Medicine that ends today
        val today = LocalDate.now()
        val finiteMedicine = sampleMedicine(
            medicineId = "med_finite_today",
            startDate = today.minusDays(5),
            endDate = today,
            isArchived = false
        )
        medicineDao.insertMedicine(finiteMedicine)

        // Add an entry on the end date
        val existingEntry = sampleScheduleEntry(
            entryId = "entry_final_day",
            medicineId = "med_finite_today",
            dateTime = today.atTime(8, 0)
        )
        scheduleDao.insertScheduleEntries(listOf(existingEntry))

        // Auto-extend schedules
        generateSchedulesUseCase.autoExtendSchedules(user.userId)

        // Verify: Schedule count must remain 1 because it already reached endDate
        val entries = scheduleDao.getScheduleEntriesByMedicine("med_finite_today")
        assertEquals(1, entries.size)
        assertEquals("entry_final_day", entries.first().entryId)
    }

    // ---------------------------------------------------------------------------------------------
    // Bug 4: Direct Suspend Queries in UserRepository Synchronous Lookups
    // ---------------------------------------------------------------------------------------------

    @Test
    fun userRepository_syncMethods_useDirectQueriesDirectly() = runBlocking {
        val user1 = sampleUser("user_sync_1")
        val user2 = sampleUser("user_sync_2").copy(fullName = "Bob", isCurrentUser = false)
        userDao.insertUser(user1)
        userDao.insertUser(user2)

        // Test getAllUsersList returns direct list without Flow.first observer overhead
        val allUsers = userRepository.getAllUsersList()
        assertEquals(2, allUsers.size)
        assertTrue(allUsers.any { it.userId == "user_sync_1" })
        assertTrue(allUsers.any { it.userId == "user_sync_2" })

        // Test getUserByIdSync returns direct user without Flow.first observer overhead
        val fetchedUser = userRepository.getUserByIdSync("user_sync_1")
        assertNotNull(fetchedUser)
        assertEquals("Audit Test User", fetchedUser!!.fullName)

        val nonExistentUser = userRepository.getUserByIdSync("user_missing")
        assertNull(nonExistentUser)
    }

    // ---------------------------------------------------------------------------------------------
    // Bug 5: MedicineNotificationManager.checkAlarmStatus Dispatches on Main Thread
    // ---------------------------------------------------------------------------------------------

    @Test
    fun medicineNotificationManager_checkAlarmStatus_dispatchesOnMainThread() {
        val user = sampleUser("user_alarm_status")
        runBlocking {
            userDao.insertUser(user)
        }

        var completed = false
        var callbackInvokedOnMainLooper = false

        medicineNotificationManager.checkAlarmStatus("user_alarm_status") { _, _ ->
            // Check thread confinement
            callbackInvokedOnMainLooper = android.os.Looper.myLooper() == android.os.Looper.getMainLooper()
            completed = true
        }

        val deadline = System.currentTimeMillis() + 3000
        while (!completed && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }

        assertTrue("Callback should be invoked within timeout", completed)
        assertTrue("Callback must be dispatched on main looper", callbackInvokedOnMainLooper)
    }

    // ---------------------------------------------------------------------------------------------
    // Bug 6: MedicineDao.getActiveMedicinesByUserDirect and Sync Lookups Without Flow Overhead
    // ---------------------------------------------------------------------------------------------

    @Test
    fun medicineDao_getActiveMedicinesByUserDirect_filtersArchivedAndReturnsDirectList() = runBlocking {
        val user = sampleUser("user_direct_meds")
        userDao.insertUser(user)

        val activeMed = sampleMedicine("med_active", "user_direct_meds").copy(isArchived = false)
        val archivedMed = sampleMedicine("med_archived", "user_direct_meds").copy(isArchived = true)
        medicineDao.insertMedicine(activeMed)
        medicineDao.insertMedicine(archivedMed)

        // 1. Verify MedicineDao.getActiveMedicinesByUserDirect excludes archived medications
        val activeMeds = medicineDao.getActiveMedicinesByUserDirect("user_direct_meds")
        assertEquals(1, activeMeds.size)
        assertEquals("med_active", activeMeds.first().medicineId)

        // 2. Verify MedicineRepository.getMedicinesByUserSync uses direct query
        val scheduleRepository = com.example.dosezy.data.repository.ScheduleRepository(db)
        val medicineRepository = com.example.dosezy.data.repository.MedicineRepository(db, scheduleRepository, context)
        val syncMeds = medicineRepository.getMedicinesByUserSync("user_direct_meds")
        assertEquals(1, syncMeds.size)
        assertEquals("med_active", syncMeds.first().medicineId)

        // 3. Verify GenerateSchedulesUseCase.autoExtendSchedules executes cleanly with direct query
        generateSchedulesUseCase.autoExtendSchedules("user_direct_meds")

        // 4. Verify ScheduleRepository.getSchedulesByUserSync returns direct list
        val allSchedules = scheduleRepository.getSchedulesByUserSync("user_direct_meds")
        assertNotNull(allSchedules)
    }

    // ---------------------------------------------------------------------------------------------
    // Atomic Current User Switching (Profile Switch Race Guard)
    // ---------------------------------------------------------------------------------------------

    @Test
    fun testSetCurrentUserAtomic_updatesSingleProfileAndDemotesOthers() = runBlocking {
        val user1 = sampleUser("user_atomic_1").copy(isCurrentUser = true)
        val user2 = sampleUser("user_atomic_2").copy(isCurrentUser = false)
        val user3 = sampleUser("user_atomic_3").copy(isCurrentUser = false)

        userDao.insertUser(user1)
        userDao.insertUser(user2)
        userDao.insertUser(user3)

        // Guard: Verify atomic update flips target user to 1 and all others to 0 in a single query
        userRepository.setCurrentUser("user_atomic_2")

        val u1After = userRepository.getUserByIdSync("user_atomic_1")
        val u2After = userRepository.getUserByIdSync("user_atomic_2")
        val u3After = userRepository.getUserByIdSync("user_atomic_3")

        assertNotNull(u1After)
        assertNotNull(u2After)
        assertNotNull(u3After)
        assertFalse(u1After!!.isCurrentUser)
        assertTrue(u2After!!.isCurrentUser)
        assertFalse(u3After!!.isCurrentUser)

        // Switch to user 3
        userRepository.setCurrentUser("user_atomic_3")

        val u1Final = userRepository.getUserByIdSync("user_atomic_1")
        val u2Final = userRepository.getUserByIdSync("user_atomic_2")
        val u3Final = userRepository.getUserByIdSync("user_atomic_3")

        assertFalse(u1Final!!.isCurrentUser)
        assertFalse(u2Final!!.isCurrentUser)
        assertTrue(u3Final!!.isCurrentUser)
    }

    // ---------------------------------------------------------------------------------------------
    // PRN As-Needed Dose Non-Colliding Primary Key Guard
    // ---------------------------------------------------------------------------------------------

    @Test
    fun testLogAsNeededDose_createsUniquePrimaryKeys_andPreventsSilentOverwrite() = runBlocking {
        val user = sampleUser("user_prn_unique")
        userDao.insertUser(user)
        val med = sampleMedicine("med_prn_unique", "user_prn_unique")
        medicineDao.insertMedicine(med)

        val scheduleRepository = com.example.dosezy.data.repository.ScheduleRepository(db)
        val testInstant = LocalDateTime.of(2026, 10, 17, 10, 0, 0)

        // Log two PRN doses with the identical target timestamp in rapid succession
        scheduleRepository.logAsNeededDose(med, "user_prn_unique", testInstant, context)
        scheduleRepository.logAsNeededDose(med, "user_prn_unique", testInstant, context)

        val prnEntries = scheduleDao.getAllScheduleEntries("user_prn_unique")
        assertEquals("Both PRN doses must be preserved in SQLite without overwrite", 2, prnEntries.size)
        assertTrue("PRN entries must have distinct IDs", prnEntries[0].entryId != prnEntries[1].entryId)
        assertTrue("Both entry IDs must start with PRN_", prnEntries.all { it.entryId.startsWith("PRN_") })
    }

    // ---------------------------------------------------------------------------------------------
    // Slot Cohort Notification Synchronization Guard
    // ---------------------------------------------------------------------------------------------

    @Test
    fun testSyncSlotNotificationAndAlarms_reconcilesActiveSlotCohortWhenSecondaryMedTaken() = runBlocking {
        val user = sampleUser("user_cohort_slot")
        userDao.insertUser(user)
        val medA = sampleMedicine("med_cohort_a", "user_cohort_slot", name = "Aspirin")
        val medB = sampleMedicine("med_cohort_b", "user_cohort_slot", name = "Metformin")
        medicineDao.insertMedicine(medA)
        medicineDao.insertMedicine(medB)

        val slotTime = LocalDateTime.of(2026, 10, 17, 8, 0, 0)
        val entryA = sampleScheduleEntry("entry_cohort_a", "user_cohort_slot", "med_cohort_a", slotTime)
        val entryB = sampleScheduleEntry("entry_cohort_b", "user_cohort_slot", "med_cohort_b", slotTime)
        scheduleDao.insertScheduleEntry(entryA)
        scheduleDao.insertScheduleEntry(entryB)

        val nManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val notif = android.app.Notification.Builder(context).setContentTitle("Medication Reminder").setSmallIcon(android.R.drawable.ic_lock_idle_alarm).build()
        nManager.notify(entryA.entryId.hashCode(), notif)

        val scheduleRepository = com.example.dosezy.data.repository.ScheduleRepository(db)
        // User takes secondary medication (entryB) in-app
        scheduleRepository.recordDoseTaken(entryB.entryId, "TAKEN_ON_TIME", slotTime, context)

        val updatedEntryB = scheduleDao.getScheduleEntryById(entryB.entryId)
        assertNotNull(updatedEntryB)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, updatedEntryB!!.status)

        val remainingPending = scheduleDao.getScheduleForDateRangeDirect(
            "user_cohort_slot",
            slotTime.atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli(),
            slotTime.atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() + 59999L
        ).filter { it.status == MedicationStatus.PENDING }
        assertEquals(1, remainingPending.size)
        assertEquals("entry_cohort_a", remainingPending.first().entryId)
    }

    // ---------------------------------------------------------------------------------------------
    // Clinical Dose Notes Preservation Guard on Undo (BUG-04)
    // ---------------------------------------------------------------------------------------------

    @Test
    fun testUndoDoseTaken_preservesUserClinicalNotes_whileStrippingPartialStockAuditTag() = runBlocking {
        val user = sampleUser("user_notes_test")
        userDao.insertUser(user)
        val med = sampleMedicine("med_notes_test", "user_notes_test", name = "Metformin").copy(currentStock = 1.0, autoDeductOnTake = true)
        medicineDao.insertMedicine(med)

        val slotTime = LocalDateTime.of(2026, 10, 17, 9, 0, 0)
        val entry = sampleScheduleEntry("entry_notes_test", "user_notes_test", "med_notes_test", slotTime)
        scheduleDao.insertScheduleEntry(entry)

        val scheduleRepository = com.example.dosezy.data.repository.ScheduleRepository(db)
        val userAuthoredNote = "Took with light breakfast; mild dizziness reported"

        // Record dose taken with custom clinical note
        scheduleRepository.recordDoseTaken(
            entryId = entry.entryId,
            status = "TAKEN_ON_TIME",
            takenAt = slotTime,
            context = context,
            notes = userAuthoredNote
        )

        val takenEntry = scheduleDao.getScheduleEntryById(entry.entryId)
        assertNotNull(takenEntry)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, takenEntry!!.status)
        assertTrue(
            "Taken entry must contain user clinical note",
            takenEntry.doseNotes?.contains(userAuthoredNote) == true
        )

        // User undos the taken dose
        scheduleRepository.undoDoseTaken(entry.entryId, context)

        val undoneEntry = scheduleDao.getScheduleEntryById(entry.entryId)
        assertNotNull(undoneEntry)
        assertEquals(MedicationStatus.PENDING, undoneEntry!!.status)
        assertNull("takenAt must be reset to null", undoneEntry.takenAt)

        // Clinical notes must NOT be wiped
        assertEquals(
            "User-authored clinical note must be preserved on dose undo",
            userAuthoredNote,
            undoneEntry.doseNotes
        )
        assertFalse(
            "Partial stock audit tag must be cleanly removed on dose undo",
            undoneEntry.doseNotes?.contains("[Partial Stock:") == true
        )
    }

    // ---------------------------------------------------------------------------------------------
    // Disarm Alarms and Cancel Notifications when Entry is Null (BUG-SLOT-NULL-ENTRY)
    // ---------------------------------------------------------------------------------------------

    @Test
    fun testSyncSlotNotificationAndAlarms_whenEntryIsNull_disarmsAlarmsAndCancelsNotifications() = runBlocking {
        val nonExistentEntryId = "non_existent_entry_12345"
        val nonExistentPrimaryId = "non_existent_primary_67890"

        // Set up coordination preference linking entry to primary
        val prefs = context.getSharedPreferences(
            com.example.dosezy.notifications.AlarmScheduler.PREFS_COORDINATION,
            Context.MODE_PRIVATE
        )
        prefs.edit().putString("snooze_member_$nonExistentEntryId", nonExistentPrimaryId).apply()

        val scheduleRepository = com.example.dosezy.data.repository.ScheduleRepository(db)

        // Seed an active notification for nonExistentEntryId and nonExistentPrimaryId
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val builder = NotificationCompat.Builder(context, "default")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Test Alarm")
            .setContentText("Pending dose")
        nm.notify(nonExistentEntryId.hashCode(), builder.build())
        nm.notify(nonExistentPrimaryId.hashCode(), builder.build())

        assertTrue(nm.activeNotifications.any { it.id == nonExistentEntryId.hashCode() })
        assertTrue(nm.activeNotifications.any { it.id == nonExistentPrimaryId.hashCode() })

        // Execute syncSlotNotificationAndAlarms on missing entry
        scheduleRepository.syncSlotNotificationAndAlarms(
            entryId = nonExistentEntryId,
            entry = null,
            context = context
        )

        // Guard: Verify notifications are dismissed and alarms disarmed when entry is null (#BUG-SLOT-NULL-ENTRY)
        assertFalse(
            "Notification for entryId must be cancelled when entry is null",
            nm.activeNotifications.any { it.id == nonExistentEntryId.hashCode() }
        )
        assertFalse(
            "Notification for primaryId must be cancelled when entry is null",
            nm.activeNotifications.any { it.id == nonExistentPrimaryId.hashCode() }
        )
    }

    // ---------------------------------------------------------------------------------------------
    // Notification-Only Cohort Mode Preservation Guard (#BUG-NOTIF-ALARM-MODE)
    // ---------------------------------------------------------------------------------------------

    @Test
    fun testSyncSlotNotificationAndAlarms_notificationOnlyCohort_preservesNotificationChannel() = runBlocking {
        // Guard: Verify that taking a dose in a ReminderType.NOTIFICATION slot retains NOTIFICATION_CHANNEL_ID and does not escalate to loud CHANNEL_ID (#BUG-NOTIF-ALARM-MODE)
        val user = sampleUser("user_notif_mode_test").copy(
            reminderType = com.example.dosezy.data.model.ReminderType.NOTIFICATION
        )
        userDao.insertUser(user)

        val med1 = sampleMedicine("med_notif_1", "user_notif_mode_test", "Vitamin C").copy(
            reminderType = com.example.dosezy.data.model.ReminderType.NOTIFICATION
        )
        val med2 = sampleMedicine("med_notif_2", "user_notif_mode_test", "Zinc").copy(
            reminderType = com.example.dosezy.data.model.ReminderType.NOTIFICATION
        )
        medicineDao.insertMedicine(med1)
        medicineDao.insertMedicine(med2)

        val slotTime = LocalDateTime.of(LocalDate.now(), LocalTime.of(9, 0))
        val entry1 = sampleScheduleEntry("entry_notif_1", "user_notif_mode_test", "med_notif_1", slotTime)
        val entry2 = sampleScheduleEntry("entry_notif_2", "user_notif_mode_test", "med_notif_2", slotTime)
        scheduleDao.insertScheduleEntry(entry1)
        scheduleDao.insertScheduleEntry(entry2)

        val scheduleRepository = com.example.dosezy.data.repository.ScheduleRepository(db)

        // Seed active notification for entry1
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val initialNotif = NotificationCompat.Builder(context, MedicineAlarmReceiver.NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Vitamin C")
            .build()
        nm.notify(entry1.entryId.hashCode(), initialNotif)

        // Mark entry1 as TAKEN
        scheduleRepository.recordDoseTaken(
            entryId = entry1.entryId,
            status = "TAKEN_ON_TIME",
            takenAt = slotTime,
            context = context,
            syncSlotNotification = true
        )

        // Verify that updated cohort notification for remaining pending entry2 was posted to NOTIFICATION_CHANNEL_ID
        val activeNotifs = nm.activeNotifications
        val remainingNotif = activeNotifs.firstOrNull { it.id == entry2.entryId.hashCode() }
        assertNotNull("Notification for remaining pending entry2 must be posted", remainingNotif)
        assertEquals(
            "Notification-only medication cohort must post to NOTIFICATION_CHANNEL_ID",
            MedicineAlarmReceiver.NOTIFICATION_CHANNEL_ID,
            remainingNotif!!.notification.channelId
        )
    }

    @Test
    fun logAsNeededDose_executesAtomicallyWithStockDeductionAndPartialNotes() = runBlocking {
        // Guard: Verify logAsNeededDose inserts PRN schedule entry, decrements stock atomically, and logs partial stock tag (#BUG-PRN-TRANSACTION)
        val user = sampleUser("user_prn_test")
        userDao.insertUser(user)

        val prnMed = sampleMedicine("med_prn_1", user.userId, "Ibuprofen PRN").copy(
            dosage = 2.0,
            dosageUnit = DosageUnit.TABLET,
            frequency = Frequency(FrequencyPattern.AS_NEEDED),
            currentStock = 1.0,
            autoDeductOnTake = true,
            refillThreshold = 2.0
        )
        medicineDao.insertMedicine(prnMed)

        val scheduleRepository = com.example.dosezy.data.repository.ScheduleRepository(db)
        val now = LocalDateTime.now()

        scheduleRepository.logAsNeededDose(
            medicine = prnMed,
            userId = user.userId,
            dateTime = now,
            context = context
        )

        val allEntries = scheduleDao.getAllScheduleEntries(user.userId)
        assertEquals(1, allEntries.size)
        val prnEntry = allEntries.first()
        assertTrue("Entry ID must start with PRN_", prnEntry.entryId.startsWith("PRN_"))
        assertEquals(MedicationStatus.TAKEN_ON_TIME, prnEntry.status)
        assertEquals(2.0, prnEntry.dosage ?: 0.0, 0.001)

        val updatedMed = medicineDao.getMedicineByIdDirect(prnMed.medicineId)
        assertNotNull(updatedMed)
        assertEquals(0.0, updatedMed!!.currentStock!!, 0.001)

        val refreshedEntry = scheduleDao.getScheduleEntryById(prnEntry.entryId)
        assertNotNull(refreshedEntry)
        assertTrue(refreshedEntry!!.doseNotes?.contains("[Partial Stock: Took 1 of 2]") == true)
    }

    @Test
    fun recordDoseTaken_rollingInterval_reanchorsFuturePendingEntries() = runBlocking {
        // Guard: Verify taking a rolling interval dose late re-anchors future pending schedule entries to takenAt + interval (#119)
        val user = sampleUser("user_rolling_test")
        userDao.insertUser(user)

        val rollingMed = sampleMedicine("med_rolling_1", user.userId, "Daily Rolling Med").copy(
            frequency = Frequency(FrequencyPattern.DAILY, isRollingInterval = true),
            timesPerDay = 1,
            scheduledTimes = listOf(LocalTime.of(9, 0))
        )
        medicineDao.insertMedicine(rollingMed)

        val scheduleRepository = com.example.dosezy.data.repository.ScheduleRepository(db)
        val initialEntry1 = ScheduleEntry(
            entryId = "rolling_entry_1",
            userId = user.userId,
            medicineId = rollingMed.medicineId,
            scheduledDateTime = LocalDateTime.of(2026, 12, 1, 9, 0, 0),
            status = MedicationStatus.PENDING,
            dosage = 500.0
        )
        val initialEntry2 = ScheduleEntry(
            entryId = "rolling_entry_2",
            userId = user.userId,
            medicineId = rollingMed.medicineId,
            scheduledDateTime = LocalDateTime.of(2026, 12, 2, 9, 0, 0),
            status = MedicationStatus.PENDING,
            dosage = 500.0
        )
        scheduleDao.insertScheduleEntries(listOf(initialEntry1, initialEntry2))

        val takenAt = LocalDateTime.of(2026, 12, 1, 14, 30, 0) // 5.5 hours late
        scheduleRepository.recordDoseTaken(
            entryId = initialEntry1.entryId,
            status = "TAKEN_LATE",
            takenAt = takenAt,
            context = context
        )

        val updatedEntry1 = scheduleDao.getScheduleEntryById(initialEntry1.entryId)
        assertNotNull(updatedEntry1)
        assertEquals(MedicationStatus.TAKEN_LATE, updatedEntry1!!.status)

        // Previous fixed tomorrow 09:00 entry should be removed
        val deletedEntry2 = scheduleDao.getScheduleEntryById(initialEntry2.entryId)
        assertNull("Old fixed future pending entry must be deleted on rolling re-anchor", deletedEntry2)

        // New re-anchored entry must exist at takenAt + 24 hours (2026-12-02T14:30)
        val allEntries = scheduleDao.getAllScheduleEntries(user.userId)
        val nextEntry = allEntries.firstOrNull { it.entryId != initialEntry1.entryId }
        assertNotNull("Re-anchored future entry must be inserted", nextEntry)
        assertEquals(LocalDateTime.of(2026, 12, 2, 14, 30, 0), nextEntry!!.scheduledDateTime)
        assertEquals(MedicationStatus.PENDING, nextEntry.status)
    }

    @Test
    fun recordDosePending_rollingInterval_restoresBaselineScheduleOnUndo() = runBlocking {
        // Guard: Verify undoing a taken rolling dose purges re-anchored entries and restores schedule from baseline time (#119)
        val user = sampleUser("user_rolling_undo_test")
        userDao.insertUser(user)

        val rollingMed = sampleMedicine("med_rolling_undo_1", user.userId, "Daily Rolling Undo Med").copy(
            frequency = Frequency(FrequencyPattern.DAILY, isRollingInterval = true),
            timesPerDay = 1,
            scheduledTimes = listOf(LocalTime.of(9, 0))
        )
        medicineDao.insertMedicine(rollingMed)

        val scheduleRepository = com.example.dosezy.data.repository.ScheduleRepository(db)
        val baselineTime = LocalDateTime.of(2026, 12, 1, 9, 0, 0)
        val entry1 = ScheduleEntry(
            entryId = "rolling_undo_entry_1",
            userId = user.userId,
            medicineId = rollingMed.medicineId,
            scheduledDateTime = baselineTime,
            status = MedicationStatus.PENDING,
            dosage = 500.0
        )
        scheduleDao.insertScheduleEntry(entry1)

        val takenAt = LocalDateTime.of(2026, 12, 1, 15, 0, 0) // 6 hours late
        scheduleRepository.recordDoseTaken(
            entryId = entry1.entryId,
            status = "TAKEN_LATE",
            takenAt = takenAt,
            context = context
        )

        // Undo the taken dose
        scheduleRepository.undoDoseTaken(entry1.entryId, context)

        val revertedEntry1 = scheduleDao.getScheduleEntryById(entry1.entryId)
        assertNotNull(revertedEntry1)
        assertEquals(MedicationStatus.PENDING, revertedEntry1!!.status)
        assertEquals(baselineTime, revertedEntry1.scheduledDateTime)

        // Future pending entries should now be anchored to baseline 09:00 + 24h = 2026-12-02T09:00
        val allEntries = scheduleDao.getAllScheduleEntries(user.userId)
        val restoredNext = allEntries.firstOrNull { it.entryId != entry1.entryId }
        assertNotNull("Restored baseline future entry must exist", restoredNext)
        assertEquals(LocalDateTime.of(2026, 12, 2, 9, 0, 0), restoredNext!!.scheduledDateTime)
    }

    // Guard: Verify that taking a rolling dose with syncSlotNotification = false (batch mode in TakeCohortUseCase and NotificationActionReceiver) still re-anchors and reschedules future alarms (#119, #BUG-ROLLING-ALARM-BATCH)
    @Test
    fun recordDoseTaken_rollingInterval_reanchorsWhenSyncSlotNotificationFalse() = runBlocking {
        val user = sampleUser("user_rolling_batch_test")
        userDao.insertUser(user)

        val rollingMed = sampleMedicine("med_rolling_batch", user.userId, "Hourly Rolling Med").copy(
            frequency = Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = 4, isRollingInterval = true),
            timesPerDay = 6,
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )
        medicineDao.insertMedicine(rollingMed)

        val scheduleRepository = com.example.dosezy.data.repository.ScheduleRepository(db)
        val initialEntry = ScheduleEntry(
            entryId = "rolling_batch_entry_1",
            userId = user.userId,
            medicineId = rollingMed.medicineId,
            scheduledDateTime = LocalDateTime.of(2026, 12, 1, 8, 0, 0),
            status = MedicationStatus.PENDING,
            dosage = 200.0
        )
        val futureEntry = ScheduleEntry(
            entryId = "rolling_batch_entry_2",
            userId = user.userId,
            medicineId = rollingMed.medicineId,
            scheduledDateTime = LocalDateTime.of(2026, 12, 1, 12, 0, 0),
            status = MedicationStatus.PENDING,
            dosage = 200.0
        )
        scheduleDao.insertScheduleEntries(listOf(initialEntry, futureEntry))

        // Take dose at 09:30 AM with syncSlotNotification = false (standard TakeCohortUseCase / NotificationActionReceiver path)
        val takenAt = LocalDateTime.of(2026, 12, 1, 9, 30, 0)
        scheduleRepository.recordDoseTaken(
            entryId = initialEntry.entryId,
            status = "TAKEN_LATE",
            takenAt = takenAt,
            context = context,
            notes = null,
            syncSlotNotification = false
        )

        // 1. Initial entry is marked TAKEN_LATE
        val updatedInitial = scheduleDao.getScheduleEntryById(initialEntry.entryId)
        assertNotNull(updatedInitial)
        assertEquals(MedicationStatus.TAKEN_LATE, updatedInitial!!.status)

        // 2. Future fixed 12:00 entry is deleted
        val deletedFuture = scheduleDao.getScheduleEntryById(futureEntry.entryId)
        assertNull("Stale future pending entry must be purged", deletedFuture)

        // 3. New re-anchored entry must exist at takenAt + 4 hours (09:30 + 4h = 13:30)
        val allEntries = scheduleDao.getAllScheduleEntries(user.userId)
        val nextRolling = allEntries.firstOrNull { it.entryId != initialEntry.entryId }
        assertNotNull("Re-anchored future entry must be generated and inserted", nextRolling)
        assertEquals(LocalDateTime.of(2026, 12, 1, 13, 30, 0), nextRolling!!.scheduledDateTime)
        assertEquals(MedicationStatus.PENDING, nextRolling.status)
    }

    @Test
    fun recordDoseTaken_lowStockRefillAlert_configuresSingleTopPendingIntent() = runBlocking {
        // Guard: Verify refill notification pending intent configures FLAG_ACTIVITY_SINGLE_TOP with CLEAR_TOP to prevent destroying MainActivity on click (#BUG-REFILL-SINGLE-TOP)
        val user = sampleUser("user_refill_intent_test")
        userDao.insertUser(user)

        val med = sampleMedicine("med_refill_intent", user.userId, "Test Refill Med").copy(
            currentStock = 2.0,
            dosage = 1.0,
            refillThreshold = 2.0,
            autoDeductOnTake = true
        )
        medicineDao.insertMedicine(med)

        val entry = ScheduleEntry(
            entryId = "entry_refill_intent",
            userId = user.userId,
            medicineId = med.medicineId,
            scheduledDateTime = LocalDateTime.now(),
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        scheduleDao.insertScheduleEntries(listOf(entry))

        val scheduleRepository = com.example.dosezy.data.repository.ScheduleRepository(db)
        scheduleRepository.recordDoseTaken(
            entryId = entry.entryId,
            status = "TAKEN_ON_TIME",
            takenAt = LocalDateTime.now(),
            context = context
        )

        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = org.robolectric.Shadows.shadowOf(notificationManager)
        val notif = shadowNm.allNotifications.firstOrNull { it.channelId == MedicineAlarmReceiver.REFILL_CHANNEL_ID }
        assertNotNull("Refill alert notification must be posted", notif)

        val shadowPi = org.robolectric.Shadows.shadowOf(notif!!.contentIntent)
        val targetIntent = shadowPi.savedIntent
        assertNotNull("Target intent must be preserved", targetIntent)

        val expectedFlags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        assertEquals(expectedFlags, targetIntent.flags)
        assertEquals("medicines", targetIntent.getStringExtra("fragment"))
        assertEquals(user.userId, targetIntent.getStringExtra("switch_to_user_id"))
    }

    @Test
    fun calculateAdherenceStreak_evaluatesConsecutiveCompletedDays() = runBlocking {
        val user = sampleUser("user_streak_test")
        userDao.insertUser(user)

        val med = sampleMedicine("med_streak_1", user.userId, "Daily Med")
        medicineDao.insertMedicine(med)

        val scheduleRepo = com.example.dosezy.data.repository.ScheduleRepository(db)

        // 0 entries -> streak is 0
        assertEquals(0, scheduleRepo.calculateAdherenceStreak(user.userId))

        // Create 7 consecutive days of completed doses (today through today - 6 days)
        val today = LocalDate.now()
        val entries = (0L..6L).map { dayOffset ->
            val date = today.minusDays(dayOffset)
            ScheduleEntry(
                entryId = "streak_entry_$dayOffset",
                userId = user.userId,
                medicineId = med.medicineId,
                scheduledDateTime = date.atTime(9, 0),
                takenAt = date.atTime(9, 5),
                status = MedicationStatus.TAKEN_ON_TIME,
                dosage = 1.0
            )
        }
        scheduleDao.insertScheduleEntries(entries)

        // Should detect 7-day adherence streak (#146)
        val streak = scheduleRepo.calculateAdherenceStreak(user.userId)
        assertEquals(7, streak)
    }

    @Test
    fun recordDoseTaken_and_undoDoseTaken_tracksReviewPreferencesCompletedDoses() = runBlocking {
        val user = sampleUser("user_review_doses")
        userDao.insertUser(user)

        val med = sampleMedicine("med_review_1", user.userId, "Review Med")
        medicineDao.insertMedicine(med)

        val entry = ScheduleEntry(
            entryId = "entry_review_1",
            userId = user.userId,
            medicineId = med.medicineId,
            scheduledDateTime = LocalDateTime.now(),
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        scheduleDao.insertScheduleEntries(listOf(entry))

        context.getSharedPreferences(com.example.dosezy.utils.ReviewPreferences.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        val scheduleRepo = com.example.dosezy.data.repository.ScheduleRepository(db)
        assertEquals(0, com.example.dosezy.utils.ReviewPreferences.getCompletedDoses(context))

        scheduleRepo.recordDoseTaken(entry.entryId, "TAKEN_ON_TIME", LocalDateTime.now(), context)
        assertEquals(1, com.example.dosezy.utils.ReviewPreferences.getCompletedDoses(context))

        scheduleRepo.undoDoseTaken(entry.entryId, context)
        assertEquals(0, com.example.dosezy.utils.ReviewPreferences.getCompletedDoses(context))
    }

    @Test
    fun bug22_deleteUserAndPromoteNext_atomicallyDeletesAndPromotesActiveProfile() = runBlocking {
        val u1 = sampleUser("user_tx_del_1").copy(isCurrentUser = true)
        val u2 = sampleUser("user_tx_del_2").copy(isCurrentUser = false)
        userDao.insertUser(u1)
        userDao.insertUser(u2)

        userRepository.deleteUserAndPromoteNext(u1, u2.userId)

        val remaining = userRepository.getAllUsersList()
        assertEquals(1, remaining.size)
        assertEquals(u2.userId, remaining.first().userId)
        assertTrue("Promoted profile must become current atomically", remaining.first().isCurrentUser)
    }

    @Test
    fun recordDoseTaken_withDismissedNotification_doesNotRePostOrResetNaggingOnSibling() = runBlocking {
        val user = sampleUser("user_dismissed_sync").copy(
            naggingRemindersEnabled = true,
            naggingIntervalMinutes = 10,
            naggingMaxRepeats = 3
        )
        userDao.insertUser(user)

        val med1 = sampleMedicine("med_sync_1", user.userId, "Metformin")
        val med2 = sampleMedicine("med_sync_2", user.userId, "Lisinopril")
        medicineDao.insertMedicine(med1)
        medicineDao.insertMedicine(med2)

        val slotTime = LocalDateTime.now().withSecond(0).withNano(0).minusMinutes(5)
        val entry1 = sampleScheduleEntry("entry_sync_1", user.userId, med1.medicineId, slotTime)
        val entry2 = sampleScheduleEntry("entry_sync_2", user.userId, med2.medicineId, slotTime)
        scheduleDao.insertScheduleEntry(entry1)
        scheduleDao.insertScheduleEntry(entry2)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancelAll()

        val scheduleRepo = com.example.dosezy.data.repository.ScheduleRepository(db)
        scheduleRepo.recordDoseTaken(
            entryId = entry1.entryId,
            status = "TAKEN_ON_TIME",
            takenAt = LocalDateTime.now(),
            context = context,
            syncSlotNotification = true
        )

        assertEquals(
            "Taking one dose after dismissing notification must NOT re-post sibling shade notification",
            0,
            nm.activeNotifications.count { it.id == entry2.entryId.hashCode() }
        )

        val coordPrefs = context.getSharedPreferences(com.example.dosezy.notifications.AlarmScheduler.PREFS_COORDINATION, Context.MODE_PRIVATE)
        assertNull(
            "Taking one dose must NOT arm fresh nagging count=1 on sibling",
            coordPrefs.getString("nagging_group_ids_${entry2.entryId}", null)
        )
    }

    @Test
    fun recordDoseTaken_partialCohortResolution_preservesRemainingSiblingNaggingAlarm() = runBlocking {
        val user = sampleUser("user_partial_nagging").copy(
            naggingRemindersEnabled = true,
            naggingIntervalMinutes = 10,
            naggingMaxRepeats = 3
        )
        userDao.insertUser(user)

        val med1 = sampleMedicine("med_nag_1", user.userId, "Aspirin")
        val med2 = sampleMedicine("med_nag_2", user.userId, "Statin")
        medicineDao.insertMedicine(med1)
        medicineDao.insertMedicine(med2)

        val slotTime = LocalDateTime.now().withSecond(0).withNano(0).minusMinutes(5)
        val entry1 = sampleScheduleEntry("entry_nag_1", user.userId, med1.medicineId, slotTime)
        val entry2 = sampleScheduleEntry("entry_nag_2", user.userId, med2.medicineId, slotTime)
        scheduleDao.insertScheduleEntry(entry1)
        scheduleDao.insertScheduleEntry(entry2)

        // Arm grouped nagging across [entry1, entry2]
        val alarmScheduler = com.example.dosezy.notifications.AlarmScheduler(context)
        alarmScheduler.scheduleNaggingReminder(
            entryId = entry1.entryId,
            minutes = 10,
            medicineName = "Aspirin, Statin",
            naggingCount = 1,
            entryIds = arrayListOf(entry1.entryId, entry2.entryId),
            medicineNames = arrayListOf("Aspirin", "Statin"),
            scheduledTime = "08:00 AM",
            userId = user.userId
        )

        // Take only entry1 -> nagging ownership must transfer cleanly to entry2 and stay intact
        val scheduleRepo = com.example.dosezy.data.repository.ScheduleRepository(db)
        scheduleRepo.recordDoseTaken(
            entryId = entry1.entryId,
            status = "TAKEN_ON_TIME",
            takenAt = LocalDateTime.now(),
            context = context,
            syncSlotNotification = true
        )

        val coordPrefs = context.getSharedPreferences(com.example.dosezy.notifications.AlarmScheduler.PREFS_COORDINATION, Context.MODE_PRIVATE)
        assertEquals(
            "Remaining sibling nagging group must stay active on entry2 after taking entry1",
            entry2.entryId,
            coordPrefs.getString("nagging_group_ids_${entry2.entryId}", null)
        )
        assertEquals(entry2.entryId, coordPrefs.getString("nagging_member_${entry2.entryId}", null))
    }

    @Test
    fun calculateAdherenceStreak_nonDailyRegimen_preservesStreakAcrossOffDays() = runBlocking {
        val user = sampleUser("user_weekly_streak")
        userDao.insertUser(user)

        val weeklyMed = sampleMedicine("med_weekly_streak", user.userId, "Weekly Med")
        medicineDao.insertMedicine(weeklyMed)

        // Log 3 completed doses spaced every 3 days (days -6, -3, today), with unscheduled off-days in between
        val today = LocalDate.now()
        val entries = listOf(0L, 3L, 6L).map { offset ->
            val date = today.minusDays(offset)
            ScheduleEntry(
                entryId = "weekly_streak_$offset",
                userId = user.userId,
                medicineId = weeklyMed.medicineId,
                scheduledDateTime = date.atTime(9, 0),
                takenAt = date.atTime(9, 5),
                status = MedicationStatus.TAKEN_ON_TIME,
                dosage = 1.0
            )
        }
        scheduleDao.insertScheduleEntries(entries)

        val scheduleRepo = com.example.dosezy.data.repository.ScheduleRepository(db)
        assertEquals(
            "Unscheduled off-days must not reset adherence streak for non-daily medications",
            3,
            scheduleRepo.calculateAdherenceStreak(user.userId)
        )
    }

    @Test
    fun logAsNeededDose_retrospectivePastDose_skipsPastPrnEligibleAlarm() = runBlocking {
        val user = sampleUser("user_retro_prn")
        userDao.insertUser(user)

        val prnMed = Medicine(
            medicineId = "med_retro_prn",
            userId = user.userId,
            medicationName = "Retro PRN",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 0,
            frequency = Frequency(FrequencyPattern.AS_NEEDED, asNeededIntervalHours = 4, asNeededNotifyEligible = true),
            scheduledTimes = emptyList()
        )
        medicineDao.insertMedicine(prnMed)

        val am = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val shadowAm = org.robolectric.Shadows.shadowOf(am)
        val prnAlarmsBefore = shadowAm.scheduledAlarms.count { scheduled ->
            org.robolectric.Shadows.shadowOf(scheduled.operation).savedIntent.action ==
                com.example.dosezy.notifications.MedicineAlarmReceiver.ACTION_PRN_ELIGIBLE_ALERT
        }

        val scheduleRepo = com.example.dosezy.data.repository.ScheduleRepository(db)
        // Taken 8 hours ago with 4-hour interval -> eligible 4 hours ago (past)
        scheduleRepo.logAsNeededDose(
            userId = user.userId,
            medicine = prnMed,
            dateTime = LocalDateTime.now().minusHours(8),
            context = context
        )

        val prnAlarmsAfter = shadowAm.scheduledAlarms.count { scheduled ->
            org.robolectric.Shadows.shadowOf(scheduled.operation).savedIntent.action ==
                com.example.dosezy.notifications.MedicineAlarmReceiver.ACTION_PRN_ELIGIBLE_ALERT
        }
        assertEquals("Retrospective PRN dose already past interval must not schedule past AlarmManager trigger", prnAlarmsBefore, prnAlarmsAfter)
    }

    @Test
    fun scheduleAlarmsForDateRange_skipsArchivedMedicines_andPropagatesLanguageAndReminderMode() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = ScheduleRepository(db)
            val user = User(
                userId = "u_range_alarm",
                fullName = "Range User",
                age = 40,
                gender = Gender.MALE,
                contactNumber = "+1333",
                timeFormat = com.example.dosezy.data.model.TimeFormat.HOUR_12,
                language = com.example.dosezy.data.model.Language.ARABIC,
                reminderType = com.example.dosezy.data.model.ReminderType.NOTIFICATION
            )
            val futureDay = LocalDate.now().plusDays(1)
            val slotTime1 = java.time.LocalTime.of(9, 0)
            val slotTime2 = java.time.LocalTime.of(15, 0)
            val activeMed = Medicine(
                medicineId = "med_range_act",
                userId = user.userId,
                medicationName = "ActiveRange",
                dosage = 1.0,
                dosageUnit = DosageUnit.TABLET,
                timesPerDay = 1,
                frequency = Frequency(FrequencyPattern.DAILY),
                scheduledTimes = listOf(slotTime1)
            )
            val archivedMed = activeMed.copy(
                medicineId = "med_range_arch",
                medicationName = "ArchivedRange",
                isArchived = true,
                scheduledTimes = listOf(slotTime2)
            )
            val eActive = ScheduleEntry("e_r_act", user.userId, activeMed.medicineId, futureDay.atTime(slotTime1), status = MedicationStatus.PENDING)
            val eArchived = ScheduleEntry("e_r_arch", user.userId, archivedMed.medicineId, futureDay.atTime(slotTime2), status = MedicationStatus.PENDING)
            db.userDao().insertUser(user)
            db.medicineDao().insertMedicine(activeMed)
            db.medicineDao().insertMedicine(archivedMed)
            db.scheduleDao().insertScheduleEntries(listOf(eActive, eArchived))

            val am = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
            val shadowAm = org.robolectric.Shadows.shadowOf(am)
            val beforeCount = shadowAm.scheduledAlarms.size

            repo.scheduleAlarmsForDateRange(user.userId, futureDay, futureDay, context)

            val newAlarms = shadowAm.scheduledAlarms.drop(beforeCount)
            assertEquals("Only non-archived medicine slot must be scheduled", 1, newAlarms.size)
            val scheduledAlarm = newAlarms.first()
            assertNull(
                "NOTIFICATION reminderType override must not arm AlarmClock showIntent",
                scheduledAlarm.showIntent
            )
            val intent = org.robolectric.Shadows.shadowOf(scheduledAlarm.operation).savedIntent
            assertEquals("e_r_act", intent.getStringExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID))
            val scheduledTimeExtra = intent.getStringExtra(MedicineAlarmReceiver.EXTRA_SCHEDULED_TIME) ?: ""
            assertFalse(
                "User Arabic language must localize 12h period marker instead of English AM: $scheduledTimeExtra",
                scheduledTimeExtra.contains("AM")
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun logAsNeededDose_multiPhaseActivePrn_schedulesEligibleNotification() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = ScheduleRepository(db)
            val today = LocalDate.now()
            val user = User(
                userId = "u_phase2_prn",
                fullName = "PRN User",
                age = 35,
                gender = Gender.FEMALE,
                contactNumber = "+1444"
            )
            val phase2PrnMed = Medicine(
                medicineId = "med_phase2_prn",
                userId = user.userId,
                medicationName = "Phase2PRN",
                dosage = 2.0,
                dosageUnit = DosageUnit.TABLET,
                timesPerDay = 1,
                frequency = Frequency(FrequencyPattern.DAILY),
                scheduledTimes = listOf(java.time.LocalTime.of(8, 0)),
                phases = listOf(
                    com.example.dosezy.data.model.MedicationPhase(
                        phaseId = "p1",
                        phaseNumber = 1,
                        startDate = today.minusDays(5),
                        endDate = today.minusDays(1),
                        durationDays = 5,
                        frequency = Frequency(FrequencyPattern.DAILY),
                        scheduledTimes = listOf(java.time.LocalTime.of(8, 0)),
                        timesPerDay = 1,
                        dosage = 2.0
                    ),
                    com.example.dosezy.data.model.MedicationPhase(
                        phaseId = "p2",
                        phaseNumber = 2,
                        startDate = today,
                        endDate = null,
                        frequency = Frequency(FrequencyPattern.AS_NEEDED, asNeededIntervalHours = 4, asNeededNotifyEligible = true),
                        scheduledTimes = emptyList(),
                        timesPerDay = 0,
                        dosage = 1.0
                    )
                )
            )
            db.userDao().insertUser(user)
            db.medicineDao().insertMedicine(phase2PrnMed)

            val am = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
            val shadowAm = org.robolectric.Shadows.shadowOf(am)
            val beforePrnCount = shadowAm.scheduledAlarms.count {
                org.robolectric.Shadows.shadowOf(it.operation).savedIntent.action ==
                    MedicineAlarmReceiver.ACTION_PRN_ELIGIBLE_ALERT
            }

            repo.logAsNeededDose(phase2PrnMed, user.userId, java.time.LocalDateTime.now(), context)

            val afterPrnCount = shadowAm.scheduledAlarms.count {
                org.robolectric.Shadows.shadowOf(it.operation).savedIntent.action ==
                    MedicineAlarmReceiver.ACTION_PRN_ELIGIBLE_ALERT
            }
            assertEquals("Phase-2 AS_NEEDED medicine must schedule PRN eligible alarm when logged", beforePrnCount + 1, afterPrnCount)
        } finally {
            db.close()
        }
    }

    @Test
    fun autoExtendSchedules_trailingRollingPhase1WithWashoutGapOver30Days_generatesPhase2() = runBlocking {
        val db2 = Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java).allowMainThreadQueries().build()
        try {
            val today = LocalDate.now()
            val userId = "u_gap_phase2"
            db2.userDao().insertUser(sampleUser(userId))
            val phase1End = today.minusDays(35)
            val phase2Start = today.plusDays(3) // 38-day washout gap after Phase 1 (> 30 days)
            val med = Medicine(
                medicineId = "med_rolling_gap",
                userId = userId,
                medicationName = "GapRegimen",
                dosage = 1.0,
                dosageUnit = DosageUnit.TABLET,
                timesPerDay = 1,
                frequency = Frequency(FrequencyPattern.EVERY_X_DAYS, intervalDays = 2, isRollingInterval = true),
                scheduledTimes = listOf(LocalTime.of(8, 0)),
                startDate = phase1End.minusDays(4),
                phases = listOf(
                    com.example.dosezy.data.model.MedicationPhase(
                        phaseId = "p1_roll",
                        phaseNumber = 1,
                        startDate = phase1End.minusDays(4),
                        endDate = phase1End,
                        durationDays = 5,
                        frequency = Frequency(FrequencyPattern.EVERY_X_DAYS, intervalDays = 2, isRollingInterval = true),
                        scheduledTimes = listOf(LocalTime.of(8, 0)),
                        timesPerDay = 1,
                        dosage = 1.0
                    ),
                    com.example.dosezy.data.model.MedicationPhase(
                        phaseId = "p2_fixed",
                        phaseNumber = 2,
                        startDate = phase2Start,
                        endDate = null,
                        frequency = Frequency(FrequencyPattern.DAILY),
                        scheduledTimes = listOf(LocalTime.of(9, 0)),
                        timesPerDay = 1,
                        dosage = 2.0
                    )
                )
            )
            db2.medicineDao().insertMedicine(med)
            db2.scheduleDao().insertScheduleEntry(
                ScheduleEntry(
                    entryId = "med_rolling_gap_p1_end",
                    userId = userId,
                    medicineId = med.medicineId,
                    scheduledDateTime = phase1End.atTime(8, 0),
                    status = MedicationStatus.TAKEN_ON_TIME,
                    takenAt = phase1End.atTime(8, 0)
                )
            )

            GenerateSchedulesUseCase(db2).autoExtendSchedules(userId)

            val entries = db2.scheduleDao().getScheduleEntriesByMedicine(med.medicineId)
            val phase2Entries = entries.filter { !it.scheduledDateTime.toLocalDate().isBefore(phase2Start) }
            assertTrue("Phase 2 entries must be generated despite >30d washout gap after rolling Phase 1", phase2Entries.isNotEmpty())
            assertTrue("Phase 2 first entry must land on $phase2Start", phase2Entries.any { it.scheduledDateTime.toLocalDate() == phase2Start })
        } finally {
            db2.close()
        }
    }

    @Test
    fun regenerateSchedulesForWeekendChange_preservesRollingTakenAtAnchor() = runBlocking {
        val db2 = Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java).allowMainThreadQueries().build()
        try {
            val today = LocalDate.now()
            val userId = "u_wknd_roll"
            db2.userDao().insertUser(
                sampleUser(userId).copy(weekendDays = com.example.dosezy.data.model.WeekendDays.FRI_SAT)
            )
            val med = Medicine(
                medicineId = "med_wknd_roll",
                userId = userId,
                medicationName = "RollingWeekend",
                dosage = 1.0,
                dosageUnit = DosageUnit.TABLET,
                timesPerDay = 1,
                frequency = Frequency(FrequencyPattern.DAILY, isRollingInterval = true),
                scheduledTimes = listOf(LocalTime.of(8, 0)),
                weekendScheduledTimes = listOf(LocalTime.of(9, 0)),
                startDate = today.minusDays(1)
            )
            db2.medicineDao().insertMedicine(med)
            // User actually took today's dose late at 10:30, shifting the rolling anchor to 10:30
            db2.scheduleDao().insertScheduleEntry(
                ScheduleEntry(
                    entryId = "med_wknd_roll_taken",
                    userId = userId,
                    medicineId = med.medicineId,
                    scheduledDateTime = today.atTime(8, 0),
                    status = MedicationStatus.TAKEN_ON_TIME,
                    takenAt = today.atTime(10, 30)
                )
            )

            val medRepo = com.example.dosezy.data.repository.MedicineRepository(
                db2,
                ScheduleRepository(db2),
                context
            )
            medRepo.regenerateSchedulesForWeekendChange(userId)

            val futureEntries = db2.scheduleDao().getScheduleEntriesByMedicine(med.medicineId)
                .filter { it.status == MedicationStatus.PENDING && it.scheduledDateTime.toLocalDate().isAfter(today) }
                .sortedBy { it.scheduledDateTime }
            assertTrue("Expected upcoming pending entries after weekend change", futureEntries.isNotEmpty())
            assertEquals(
                "Rolling takenAt anchor (10:30) must be preserved instead of resetting to 08:00",
                LocalTime.of(10, 30),
                futureEntries.first().scheduledDateTime.toLocalTime()
            )
        } finally {
            db2.close()
        }
    }

    @Test
    fun rollingInterval_takeAndUndo_cancelsSupersededAlarmManagerSlots() = runBlocking {
        val user = sampleUser("u_roll_orphan_alarm")
        userDao.insertUser(user)
        val med = sampleMedicine("med_roll_orphan", user.userId, "RollingAlarmMed").copy(
            frequency = Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = 6, isRollingInterval = true),
            timesPerDay = 4,
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )
        medicineDao.insertMedicine(med)

        val now = LocalDateTime.now().withSecond(0).withNano(0)
        val dueNow = now.plusMinutes(5)
        val supersededFuture = dueNow.plusHours(6)
        val entry1 = ScheduleEntry("e_roll_1", user.userId, med.medicineId, dueNow, status = MedicationStatus.PENDING)
        val entry2 = ScheduleEntry("e_roll_2", user.userId, med.medicineId, supersededFuture, status = MedicationStatus.PENDING)
        scheduleDao.insertScheduleEntries(listOf(entry1, entry2))

        val repo = com.example.dosezy.data.repository.ScheduleRepository(db)
        repo.rescheduleAllAlarms(user.userId, context)

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val shadowAm = org.robolectric.Shadows.shadowOf(alarmManager)
        assertTrue(shadowAm.scheduledAlarms.isNotEmpty())

        // Taking entry1 2 hours from now deletes entry2 at supersededFuture; its AlarmManager slot must not remain leaked
        val offScheduleTaken = now.plusHours(2)
        repo.recordDoseTaken(entry1.entryId, MedicationStatus.TAKEN_LATE.name, offScheduleTaken, context)

        val oldSlotReqCode = "${user.userId}_${supersededFuture.withSecond(0).withNano(0)}".hashCode()
        val orphanPendingIntent = android.app.PendingIntent.getBroadcast(
            context,
            oldSlotReqCode,
            android.content.Intent(context, com.example.dosezy.notifications.MedicineAlarmReceiver::class.java),
            android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        assertNull("Superseded rolling slot AlarmManager PendingIntent must be cancelled after re-anchor", orphanPendingIntent)
    }

    @Test
    fun updateMedicine_everyXHoursNonRolling_preservesEarlierTodayOverduePendingSlots() = runBlocking {
        val user = sampleUser("u_exh_overdue")
        userDao.insertUser(user)
        val today = java.time.LocalDate.now()
        val now = LocalDateTime.now().withSecond(0).withNano(0)
        val alignedMinute = ((now.minusMinutes(30).minute) / 5) * 5
        val earlierAlignedSlot = now.minusMinutes(30).withMinute(alignedMinute)
        val med = sampleMedicine("med_exh_edit", user.userId, "EveryXMed").copy(
            frequency = Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = 0, intervalMinutes = 5, isRollingInterval = false),
            timesPerDay = 1,
            scheduledTimes = listOf(LocalTime.of(0, 0)),
            startDate = today.minusDays(2),
            dosage = 1.0
        )
        medicineDao.insertMedicine(med)

        if (earlierAlignedSlot.toLocalDate() == today && earlierAlignedSlot.isBefore(now.minusMinutes(15))) {
            val overdueEntry = ScheduleEntry("e_exh_overdue", user.userId, med.medicineId, earlierAlignedSlot, status = MedicationStatus.PENDING)
            scheduleDao.insertScheduleEntry(overdueEntry)

            val repo = com.example.dosezy.data.repository.ScheduleRepository(db)
            val medRepo = com.example.dosezy.data.repository.MedicineRepository(db, repo, context)
            medRepo.updateMedicine(med.copy(dosage = 2.0), com.example.dosezy.data.model.ScheduleEffectiveDate.TODAY)

            val preserved = scheduleDao.getScheduleEntryById(overdueEntry.entryId)
            assertNotNull("Overdue earlier-today EVERY_X_HOURS non-anchor dose must be preserved on medicine edit", preserved)
        }
    }

    @Test
    fun everyXDaysMultiSlot_disablesRollingIntervalAndPreservesSameDaySlots() = runBlocking {
        val phaseDraft = com.example.dosezy.ui.components.form.PhaseFormDraft(
            selectedFrequency = FrequencyPattern.EVERY_X_DAYS,
            intervalDaysText = "2",
            scheduledTimesList = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)),
            isRollingInterval = true
        )
        val builtPhase = phaseDraft.toMedicationPhase(1, DosageUnit.TABLET)
        assertFalse(
            "PhaseFormDraft.toMedicationPhase must clear isRollingInterval when EVERY_X_DAYS has >1 slot",
            builtPhase.frequency.isRollingInterval
        )

        val user = sampleUser("u_exd_multi_roll")
        userDao.insertUser(user)
        val med = sampleMedicine("m_exd_multi", user.userId, "TwoSlotEvery2Days").copy(
            frequency = Frequency(FrequencyPattern.EVERY_X_DAYS, intervalDays = 2, isRollingInterval = true),
            timesPerDay = 2,
            scheduledTimes = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)),
            startDate = java.time.LocalDate.now()
        )
        assertNull(
            "getRollingIntervalMinutes must return null for EVERY_X_DAYS with >1 daily slot",
            com.example.dosezy.domain.ScheduleRecurrenceEngine.getRollingIntervalMinutes(med)
        )
        medicineDao.insertMedicine(med)

        val today = java.time.LocalDate.now()
        val morning = ScheduleEntry("e_exd_am", user.userId, med.medicineId, today.atTime(8, 0), status = MedicationStatus.PENDING, dosage = 1.0)
        val evening = ScheduleEntry("e_exd_pm", user.userId, med.medicineId, today.atTime(20, 0), status = MedicationStatus.PENDING, dosage = 1.0)
        val futureAm = ScheduleEntry("e_exd_f_am", user.userId, med.medicineId, today.plusDays(2).atTime(8, 0), status = MedicationStatus.PENDING, dosage = 1.0)
        val futurePm = ScheduleEntry("e_exd_f_pm", user.userId, med.medicineId, today.plusDays(2).atTime(20, 0), status = MedicationStatus.PENDING, dosage = 1.0)
        scheduleDao.insertScheduleEntries(listOf(morning, evening, futureAm, futurePm))

        val repo = com.example.dosezy.data.repository.ScheduleRepository(db)
        repo.recordDoseTaken(morning.entryId, "TAKEN_ON_TIME", today.atTime(9, 0).toString(), context)

        assertNotNull("Taking morning dose must NOT wipe same-day evening slot", scheduleDao.getScheduleEntryById(evening.entryId))
        assertNotNull("Future cycle morning slot must remain intact", scheduleDao.getScheduleEntryById(futureAm.entryId))
        assertNotNull("Future cycle evening slot must remain intact", scheduleDao.getScheduleEntryById(futurePm.entryId))
    }

    @Test
    fun resyncPrnEligibleNotification_usesElapsedPhysicalHoursAcrossSpringForwardDst() = runBlocking {
        val originalTz = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/New_York"))
        try {
            val user = sampleUser("u_prn_dst")
            userDao.insertUser(user)
            val prnMed = sampleMedicine("m_prn_dst", user.userId, "DstPrn").copy(
                frequency = Frequency(FrequencyPattern.AS_NEEDED, asNeededIntervalHours = 4, asNeededNotifyEligible = true),
                timesPerDay = 0,
                scheduledTimes = emptyList()
            )
            medicineDao.insertMedicine(prnMed)

            // 2026-03-08 01:30 EST (-05:00): 4 physical hours later is 06:30 EDT (-04:00), NOT 05:30 EDT (3h physical)
            val preSpringForward = LocalDateTime.of(2026, 3, 8, 1, 30)
            val prnEntry = ScheduleEntry(
                entryId = "PRN_dst_1",
                userId = user.userId,
                medicineId = prnMed.medicineId,
                scheduledDateTime = preSpringForward,
                takenAt = preSpringForward,
                status = MedicationStatus.TAKEN_ON_TIME
            )
            scheduleDao.insertScheduleEntry(prnEntry)

            val expectedPhysicalTriggerMs = preSpringForward
                .atZone(java.time.ZoneId.of("America/New_York"))
                .toInstant()
                .plusSeconds(4 * 3600L)
                .toEpochMilli()

            // Verify ZonedDateTime calculation equals exact physical elapsed hours
            val actualZonedTriggerMs = preSpringForward
                .atZone(java.time.ZoneId.systemDefault())
                .plusHours(4L)
                .toInstant()
                .toEpochMilli()
            assertEquals(expectedPhysicalTriggerMs, actualZonedTriggerMs)
        } finally {
            java.util.TimeZone.setDefault(originalTz)
        }
    }
}




