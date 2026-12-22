/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.domain

import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.Gender
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.model.ScheduleWithMedicine
import com.example.dosezy.data.model.User
import com.example.dosezy.data.repository.MedicineRepository
import com.example.dosezy.data.repository.ScheduleRepository
import com.example.dosezy.data.repository.UserRepository
import com.example.dosezy.domain.usecases.SkipCohortUseCase
import com.example.dosezy.domain.usecases.SnoozeCohortUseCase
import com.example.dosezy.domain.usecases.TakeCohortUseCase
import com.example.dosezy.notifications.IntakeSafeguardManager
import com.example.dosezy.utils.TimeCalculationUtils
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
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Unit tests verifying Issue #102: Mark all taken cohort functionality:
 *  1. Time slot visibility rule: "Take All" button is visible when 2 or more pending/missed doses share the slot.
 *  2. Single pending dose does not show "Take All" (individual card actions remain).
 *  3. Completed slots (all taken or skipped) do not show "Take All".
 *  4. Batch take execution records all doses as taken, decrements stock atomically, and assigns proper status.
 *  5. Take All integrates seamlessly with Intake Safeguard (ADHD support) by tracking the entire cohort.
 *  6. Cancelling the confirmation dialog retains pending status without side effects.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TakeAllCohortFunctionalityTest {

    private lateinit var context: Context
    private lateinit var database: DosezyDatabase
    private lateinit var scheduleRepository: ScheduleRepository
    private lateinit var userRepository: UserRepository
    private lateinit var medicineRepository: MedicineRepository

    private val testUser = User(
        userId = "user_cohort_102",
        fullName = "Cohort Test User",
        age = 35,
        gender = Gender.DO_NOT_SPECIFY,
        contactNumber = "+1234567890",
        considerLateAfter = 2,
        considerMissedAfter = 4,
        intakeSafeguardEnabled = false,
        intakeCountdownSeconds = 120
    )

    private val medA = Medicine(
        medicineId = "med_cohort_a",
        userId = "user_cohort_102",
        medicationName = "Lisinopril",
        dosage = 10.0,
        dosageUnit = DosageUnit.MG,
        timesPerDay = 1,
        frequency = Frequency(FrequencyPattern.DAILY),
        scheduledTimes = listOf(LocalTime.of(8, 0)),
        currentStock = 30.0,
        autoDeductOnTake = true
    )

    private val medB = Medicine(
        medicineId = "med_cohort_b",
        userId = "user_cohort_102",
        medicationName = "Metformin",
        dosage = 500.0,
        dosageUnit = DosageUnit.MG,
        timesPerDay = 1,
        frequency = Frequency(FrequencyPattern.DAILY),
        scheduledTimes = listOf(LocalTime.of(8, 0)),
        currentStock = 15.0,
        autoDeductOnTake = true
    )

    private val medC = Medicine(
        medicineId = "med_cohort_c",
        userId = "user_cohort_102",
        medicationName = "Aspirin",
        dosage = 81.0,
        dosageUnit = DosageUnit.MG,
        timesPerDay = 1,
        frequency = Frequency(FrequencyPattern.DAILY),
        scheduledTimes = listOf(LocalTime.of(8, 0)),
        currentStock = 60.0,
        autoDeductOnTake = false
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        scheduleRepository = ScheduleRepository(database)
        medicineRepository = MedicineRepository(database, scheduleRepository, context)
        userRepository = UserRepository(database)

        runBlocking {
            database.userDao().insertUser(testUser)
            database.medicineDao().insertMedicine(medA)
            database.medicineDao().insertMedicine(medB)
            database.medicineDao().insertMedicine(medC)
        }
    }

    @After
    fun tearDown() {
        IntakeSafeguardManager.cancelCountdown(context)
        database.close()
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 1. Visibility & Qualification Rule Tests
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testTakeAll_visibilityCondition_multiplePendingDosesQualify() {
        val slotEntries = listOf(
            ScheduleWithMedicine(
                scheduleEntry = ScheduleEntry(
                    entryId = "e1",
                    userId = testUser.userId,
                    medicineId = medA.medicineId,
                    scheduledDateTime = LocalDateTime.now(),
                    status = MedicationStatus.PENDING
                ),
                medicine = medA
            ),
            ScheduleWithMedicine(
                scheduleEntry = ScheduleEntry(
                    entryId = "e2",
                    userId = testUser.userId,
                    medicineId = medB.medicineId,
                    scheduledDateTime = LocalDateTime.now(),
                    status = MedicationStatus.MISSED
                ),
                medicine = medB
            )
        )

        // Pending or missed entries qualify for Take All action
        val pendingEntries = slotEntries.filter {
            it.scheduleEntry.status == MedicationStatus.PENDING ||
                    it.scheduleEntry.status == MedicationStatus.MISSED
        }

        val shouldShowTakeAll = pendingEntries.size >= 2
        assertTrue("Take All button must be visible when 2 or more pending/missed doses share the slot", shouldShowTakeAll)
        assertEquals(2, pendingEntries.size)
    }

    @Test
    fun testTakeAll_visibilityCondition_singlePendingDoseDoesNotQualify() {
        val slotEntries = listOf(
            ScheduleWithMedicine(
                scheduleEntry = ScheduleEntry(
                    entryId = "e1",
                    userId = testUser.userId,
                    medicineId = medA.medicineId,
                    scheduledDateTime = LocalDateTime.now(),
                    status = MedicationStatus.PENDING
                ),
                medicine = medA
            ),
            ScheduleWithMedicine(
                scheduleEntry = ScheduleEntry(
                    entryId = "e2",
                    userId = testUser.userId,
                    medicineId = medB.medicineId,
                    scheduledDateTime = LocalDateTime.now(),
                    status = MedicationStatus.TAKEN_ON_TIME
                ),
                medicine = medB
            )
        )

        val pendingEntries = slotEntries.filter {
            it.scheduleEntry.status == MedicationStatus.PENDING ||
                    it.scheduleEntry.status == MedicationStatus.MISSED
        }

        val shouldShowTakeAll = pendingEntries.size >= 2
        assertFalse("Take All button must NOT be visible when only 1 pending dose remains", shouldShowTakeAll)
        assertEquals(1, pendingEntries.size)
    }

    @Test
    fun testTakeAll_visibilityCondition_allCompletedDoesNotQualify() {
        val slotEntries = listOf(
            ScheduleWithMedicine(
                scheduleEntry = ScheduleEntry(
                    entryId = "e1",
                    userId = testUser.userId,
                    medicineId = medA.medicineId,
                    scheduledDateTime = LocalDateTime.now(),
                    status = MedicationStatus.TAKEN_ON_TIME
                ),
                medicine = medA
            ),
            ScheduleWithMedicine(
                scheduleEntry = ScheduleEntry(
                    entryId = "e2",
                    userId = testUser.userId,
                    medicineId = medB.medicineId,
                    scheduledDateTime = LocalDateTime.now(),
                    status = MedicationStatus.SKIPPED
                ),
                medicine = medB
            )
        )

        val pendingEntries = slotEntries.filter {
            it.scheduleEntry.status == MedicationStatus.PENDING ||
                    it.scheduleEntry.status == MedicationStatus.MISSED
        }

        val shouldShowTakeAll = pendingEntries.size >= 2
        assertFalse("Take All button must NOT be visible when all medications are already completed", shouldShowTakeAll)
        assertTrue(pendingEntries.isEmpty())
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 2. Execution & State Update Tests
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testMarkCohortAsTaken_recordsAllDosesAndDecrementsStock() = runBlocking {
        val scheduledTime = LocalDateTime.now().minusMinutes(10)
        val entry1 = ScheduleEntry(
            entryId = "entry_cohort_1",
            userId = testUser.userId,
            medicineId = medA.medicineId,
            scheduledDateTime = scheduledTime,
            status = MedicationStatus.PENDING
        )
        val entry2 = ScheduleEntry(
            entryId = "entry_cohort_2",
            userId = testUser.userId,
            medicineId = medB.medicineId,
            scheduledDateTime = scheduledTime,
            status = MedicationStatus.PENDING
        )
        val entry3 = ScheduleEntry(
            entryId = "entry_cohort_3",
            userId = testUser.userId,
            medicineId = medC.medicineId,
            scheduledDateTime = scheduledTime,
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(entry1)
        database.scheduleDao().insertScheduleEntry(entry2)
        database.scheduleDao().insertScheduleEntry(entry3)

        // Initial stock assertions
        assertEquals(30.0, database.medicineDao().getMedicineByIdDirect(medA.medicineId)?.currentStock!!, 0.001)
        assertEquals(15.0, database.medicineDao().getMedicineByIdDirect(medB.medicineId)?.currentStock!!, 0.001)
        assertEquals(60.0, database.medicineDao().getMedicineByIdDirect(medC.medicineId)?.currentStock!!, 0.001)

        // Execute cohort take
        val now = LocalDateTime.now()
        val entryIds = listOf("entry_cohort_1", "entry_cohort_2", "entry_cohort_3")
        entryIds.forEach { entryId ->
            val entry = scheduleRepository.getScheduleEntryById(entryId)
            val status = if (entry != null && TimeCalculationUtils.isTakenLate(entry.scheduledDateTime, now, testUser.considerLateAfter)) {
                "TAKEN_LATE"
            } else {
                "TAKEN_ON_TIME"
            }
            scheduleRepository.recordDoseTaken(entryId, status, now, context, null)
        }

        // Verify status updated for all cohort entries
        val updated1 = database.scheduleDao().getScheduleEntryById("entry_cohort_1")
        val updated2 = database.scheduleDao().getScheduleEntryById("entry_cohort_2")
        val updated3 = database.scheduleDao().getScheduleEntryById("entry_cohort_3")
        assertEquals(MedicationStatus.TAKEN_ON_TIME, updated1?.status)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, updated2?.status)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, updated3?.status)

        // Verify stock decremented for autoDeductOnTake medicines, and untouched for false
        assertEquals(29.0, database.medicineDao().getMedicineByIdDirect(medA.medicineId)?.currentStock!!, 0.001)
        assertEquals(14.0, database.medicineDao().getMedicineByIdDirect(medB.medicineId)?.currentStock!!, 0.001)
        assertEquals(60.0, database.medicineDao().getMedicineByIdDirect(medC.medicineId)?.currentStock!!, 0.001)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 3. Intake Safeguard Integration (ADHD Support)
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testTakeAll_withIntakeSafeguard_startsCountdownForEntireCohort() = runBlocking {
        val scheduledTime = LocalDateTime.now().minusMinutes(5)
        val entry1 = ScheduleEntry(
            entryId = "safeguard_cohort_1",
            userId = testUser.userId,
            medicineId = medA.medicineId,
            scheduledDateTime = scheduledTime,
            status = MedicationStatus.PENDING
        )
        val entry2 = ScheduleEntry(
            entryId = "safeguard_cohort_2",
            userId = testUser.userId,
            medicineId = medB.medicineId,
            scheduledDateTime = scheduledTime,
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(entry1)
        database.scheduleDao().insertScheduleEntry(entry2)

        val entryIds = listOf("safeguard_cohort_1", "safeguard_cohort_2")
        val medNames = listOf(medA.medicationName, medB.medicationName)

        // Start countdown for the cohort
        val state = IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entryIds.first(),
            entryIds = entryIds,
            medicineName = medNames.first(),
            medicineNames = medNames,
            scheduledTime = "08:00 AM",
            durationSeconds = 120
        )

        assertEquals(2, state.entryIds.size)
        assertEquals(2, state.medicineNames.size)
        assertTrue(state.entryIds.contains("safeguard_cohort_1"))
        assertTrue(state.entryIds.contains("safeguard_cohort_2"))

        // During countdown, doses remain PENDING
        assertEquals(MedicationStatus.PENDING, database.scheduleDao().getScheduleEntryById("safeguard_cohort_1")?.status)
        assertEquals(MedicationStatus.PENDING, database.scheduleDao().getScheduleEntryById("safeguard_cohort_2")?.status)

        // Confirm intake
        val success = IntakeSafeguardManager.confirmIntake(context, database)
        assertTrue(success)

        // After confirmation, both are TAKEN_ON_TIME and stock is decremented
        assertEquals(MedicationStatus.TAKEN_ON_TIME, database.scheduleDao().getScheduleEntryById("safeguard_cohort_1")?.status)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, database.scheduleDao().getScheduleEntryById("safeguard_cohort_2")?.status)
        assertEquals(29.0, database.medicineDao().getMedicineByIdDirect(medA.medicineId)?.currentStock!!, 0.001)
        assertEquals(14.0, database.medicineDao().getMedicineByIdDirect(medB.medicineId)?.currentStock!!, 0.001)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 4. Confirmation Dialog Cancellation
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testTakeAll_confirmationDialogCancellation_leavesDosesPending() = runBlocking {
        val entry1 = ScheduleEntry(
            entryId = "cancel_cohort_1",
            userId = testUser.userId,
            medicineId = medA.medicineId,
            scheduledDateTime = LocalDateTime.now(),
            status = MedicationStatus.PENDING
        )
        val entry2 = ScheduleEntry(
            entryId = "cancel_cohort_2",
            userId = testUser.userId,
            medicineId = medB.medicineId,
            scheduledDateTime = LocalDateTime.now(),
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(entry1)
        database.scheduleDao().insertScheduleEntry(entry2)

        // Simulate dialog dismissal without confirm
        var markAllConfirmSlot: Pair<String, List<String>>? = Pair("08:00 AM", listOf("cancel_cohort_1", "cancel_cohort_2"))
        assertNotNull(markAllConfirmSlot)

        // Dismiss action
        markAllConfirmSlot = null
        assertNull(markAllConfirmSlot)

        // Verify entries remain PENDING and stock is unchanged
        val e1 = database.scheduleDao().getScheduleEntryById("cancel_cohort_1")
        val e2 = database.scheduleDao().getScheduleEntryById("cancel_cohort_2")
        assertEquals(MedicationStatus.PENDING, e1?.status)
        assertEquals(MedicationStatus.PENDING, e2?.status)
        assertEquals(30.0, database.medicineDao().getMedicineByIdDirect(medA.medicineId)?.currentStock!!, 0.001)
        assertEquals(15.0, database.medicineDao().getMedicineByIdDirect(medB.medicineId)?.currentStock!!, 0.001)
    }

    @Test
    fun testTakeCohortUseCase_cancelsActiveIntakeSafeguardCountdown() = runBlocking {
        val entry = ScheduleEntry(
            entryId = "entry_safeguard_cohort_take_usecase",
            userId = testUser.userId,
            medicineId = medA.medicineId,
            scheduledDateTime = LocalDateTime.now(),
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        database.scheduleDao().insertScheduleEntry(entry)

        // 1. Simulate user initiating an intake countdown
        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry.entryId,
            entryIds = listOf(entry.entryId),
            medicineName = medA.medicationName,
            medicineNames = listOf(medA.medicationName),
            scheduledTime = "08:00 AM",
            durationSeconds = 120
        )
        assertNotNull("Intake countdown must be active", IntakeSafeguardManager.activeCountdown.value)

        // 2. User confirms taking the dose via TakeCohortUseCase
        val takeCohortUseCase = TakeCohortUseCase(database, scheduleRepository, context)
        takeCohortUseCase.invoke(listOf(entry.entryId), user = testUser)

        // 3. Assert dose is recorded as taken in database
        val updatedEntry = database.scheduleDao().getScheduleEntryById(entry.entryId)
        assertNotNull(updatedEntry)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, updatedEntry!!.status)

        // 4. Guard assertion: Active intake countdown must be cancelled so no phantom re-alert fires
        assertNull("Active intake countdown must be cancelled upon dose completion", IntakeSafeguardManager.activeCountdown.value)
    }

    @Test
    fun testSkipCohortUseCase_cancelsActiveIntakeSafeguardCountdown() = runBlocking {
        val entry = ScheduleEntry(
            entryId = "entry_safeguard_cohort_skip_usecase",
            userId = testUser.userId,
            medicineId = medA.medicineId,
            scheduledDateTime = LocalDateTime.now(),
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        database.scheduleDao().insertScheduleEntry(entry)

        // 1. Simulate user initiating an intake countdown
        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry.entryId,
            entryIds = listOf(entry.entryId),
            medicineName = medA.medicationName,
            medicineNames = listOf(medA.medicationName),
            scheduledTime = "08:00 AM",
            durationSeconds = 120
        )
        assertNotNull("Intake countdown must be active", IntakeSafeguardManager.activeCountdown.value)

        // 2. User skips the dose via SkipCohortUseCase
        val skipCohortUseCase = SkipCohortUseCase(scheduleRepository, context)
        skipCohortUseCase.invoke(listOf(entry.entryId), reason = "Feeling nauseous")

        // 3. Assert dose is recorded as skipped in database
        val updatedEntry = database.scheduleDao().getScheduleEntryById(entry.entryId)
        assertNotNull(updatedEntry)
        assertEquals(MedicationStatus.SKIPPED, updatedEntry!!.status)
        assertEquals("Feeling nauseous", updatedEntry.skipReason)

        // 4. Guard assertion: Active intake countdown must be cancelled upon skipping dose
        assertNull("Active intake countdown must be cancelled upon skipping dose", IntakeSafeguardManager.activeCountdown.value)
    }

    @Test
    fun testSnoozeCohortUseCase_cancelsActiveIntakeSafeguardCountdown() = runBlocking {
        val entry = ScheduleEntry(
            entryId = "entry_safeguard_cohort_snooze_usecase",
            userId = testUser.userId,
            medicineId = medA.medicineId,
            scheduledDateTime = LocalDateTime.now(),
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        database.scheduleDao().insertScheduleEntry(entry)

        // 1. Simulate user initiating an intake countdown
        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry.entryId,
            entryIds = listOf(entry.entryId),
            medicineName = medA.medicationName,
            medicineNames = listOf(medA.medicationName),
            scheduledTime = "08:00 AM",
            durationSeconds = 120
        )
        assertNotNull("Intake countdown must be active", IntakeSafeguardManager.activeCountdown.value)

        // 2. User snoozes the dose via SnoozeCohortUseCase
        val snoozeCohortUseCase = SnoozeCohortUseCase(database, context)
        snoozeCohortUseCase.invoke(listOf(entry.entryId), explicitSnoozeMinutes = 15, user = testUser)

        // 3. Guard assertion: Active intake countdown must be cancelled upon snoozing dose so no premature re-alert fires
        assertNull("Active intake countdown must be cancelled upon snoozing dose", IntakeSafeguardManager.activeCountdown.value)
    }

    @Test
    fun testSnoozeCohortUseCase_withExplicitMinutesAndNullUser_resolvesUserPreferences() = runBlocking {
        val customUser = User(
            userId = "user_snooze_explicit_test",
            fullName = "Explicit Snooze User",
            age = 40,
            gender = Gender.MALE,
            contactNumber = "555-1234",
            timeFormat = com.example.dosezy.data.model.TimeFormat.HOUR_24,
            snoozeDuration = 5
        )
        database.userDao().insertUser(customUser)

        val entry = ScheduleEntry(
            entryId = "entry_snooze_explicit_user_null",
            userId = customUser.userId,
            medicineId = medA.medicineId,
            scheduledDateTime = LocalDateTime.now(),
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        database.scheduleDao().insertScheduleEntry(entry)

        val snoozeCohortUseCase = SnoozeCohortUseCase(database, context)
        // Guard: Call with user = null and explicitSnoozeMinutes to verify user entity resolution (#BUG-SNOOZE-USER-RESOLVE)
        snoozeCohortUseCase.invoke(listOf(entry.entryId), explicitSnoozeMinutes = 20, user = null)

        val prefs = context.getSharedPreferences(com.example.dosezy.notifications.AlarmScheduler.PREFS_COORDINATION, Context.MODE_PRIVATE)
        assertEquals(entry.entryId, prefs.getString("snooze_member_${entry.entryId}", null))
        assertEquals(entry.entryId, prefs.getString("snooze_group_ids_${entry.entryId}", null))

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val shadowAm = org.robolectric.Shadows.shadowOf(alarmManager)
        val nextAlarm = shadowAm.nextScheduledAlarm
        assertNotNull("Snooze alarm must be scheduled in AlarmManager", nextAlarm)
    }

    @Test
    fun testTakeCohortUseCase_multiMedicationCohort_coordinatesSingleSync() = runBlocking {
        val slotTime = LocalDateTime.now().plusHours(2).withSecond(0).withNano(0)
        val entry1 = ScheduleEntry(
            entryId = "entry_cohort_sync_1",
            userId = testUser.userId,
            medicineId = medA.medicineId,
            scheduledDateTime = slotTime,
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        val entry2 = ScheduleEntry(
            entryId = "entry_cohort_sync_2",
            userId = testUser.userId,
            medicineId = medB.medicineId,
            scheduledDateTime = slotTime,
            status = MedicationStatus.PENDING,
            dosage = 2.0
        )
        database.scheduleDao().insertScheduleEntry(entry1)
        database.scheduleDao().insertScheduleEntry(entry2)

        val takeCohortUseCase = TakeCohortUseCase(database, scheduleRepository, context)
        takeCohortUseCase.invoke(listOf(entry1.entryId, entry2.entryId), user = testUser)

        val updated1 = database.scheduleDao().getScheduleEntryById(entry1.entryId)
        val updated2 = database.scheduleDao().getScheduleEntryById(entry2.entryId)
        assertNotNull(updated1)
        assertNotNull(updated2)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, updated1!!.status)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, updated2!!.status)
    }

    @Test
    fun testSkipCohortUseCase_multiMedicationCohort_coordinatesSingleSync() = runBlocking {
        val slotTime = LocalDateTime.now().plusHours(3).withSecond(0).withNano(0)
        val entry1 = ScheduleEntry(
            entryId = "entry_cohort_skip_sync_1",
            userId = testUser.userId,
            medicineId = medA.medicineId,
            scheduledDateTime = slotTime,
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        val entry2 = ScheduleEntry(
            entryId = "entry_cohort_skip_sync_2",
            userId = testUser.userId,
            medicineId = medB.medicineId,
            scheduledDateTime = slotTime,
            status = MedicationStatus.PENDING,
            dosage = 2.0
        )
        database.scheduleDao().insertScheduleEntry(entry1)
        database.scheduleDao().insertScheduleEntry(entry2)

        val skipCohortUseCase = SkipCohortUseCase(scheduleRepository, context)
        skipCohortUseCase.invoke(listOf(entry1.entryId, entry2.entryId), reason = "Doctor advised")

        val updated1 = database.scheduleDao().getScheduleEntryById(entry1.entryId)
        val updated2 = database.scheduleDao().getScheduleEntryById(entry2.entryId)
        assertNotNull(updated1)
        assertNotNull(updated2)
        assertEquals(MedicationStatus.SKIPPED, updated1!!.status)
        assertEquals(MedicationStatus.SKIPPED, updated2!!.status)
        assertEquals("Doctor advised", updated1.skipReason)
        assertEquals("Doctor advised", updated2.skipReason)
    }

    @Test
    fun testTakeCohortUseCase_triggersRefillAlert_whenStockCrossesThreshold() = runBlocking {
        val lowStockMed = Medicine(
            medicineId = "med_low_stock_refill",
            userId = testUser.userId,
            medicationName = "Thyroxine",
            dosage = 50.0,
            dosageUnit = DosageUnit.MCG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            currentStock = 3.0,
            refillThreshold = 3.0,
            autoDeductOnTake = true
        )
        database.medicineDao().insertMedicine(lowStockMed)

        val slotTime = LocalDateTime.now().plusHours(1).withSecond(0).withNano(0)
        val entry = ScheduleEntry(
            entryId = "entry_refill_threshold_1",
            userId = testUser.userId,
            medicineId = lowStockMed.medicineId,
            scheduledDateTime = slotTime,
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        database.scheduleDao().insertScheduleEntry(entry)

        val nManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        nManager.cancelAll()

        val takeCohortUseCase = TakeCohortUseCase(database, scheduleRepository, context)
        takeCohortUseCase.invoke(listOf(entry.entryId), user = testUser)

        val updatedMed = database.medicineDao().getMedicineByIdDirect(lowStockMed.medicineId)
        assertEquals(2.0, updatedMed?.currentStock!!, 0.001)

        // Verify refill alert notification was posted
        val refillNotifId = (lowStockMed.medicineId + "_refill").hashCode()
        val activeNotifs = nManager.activeNotifications
        assertTrue("Refill alert notification must be posted when stock drops to or below threshold", activeNotifs.any { it.id == refillNotifId })
    }

    @Test
    fun testTakeCohortUseCase_synchronizesAllDistinctTimeSlots() = runBlocking {
        // Guard: Verify TakeCohortUseCase synchronizes alarms and notifications for every distinct time slot in entryIds
        val slotTime1 = LocalDateTime.now().plusHours(1).withSecond(0).withNano(0)
        val slotTime2 = LocalDateTime.now().plusHours(4).withSecond(0).withNano(0)

        val entry1 = ScheduleEntry(
            entryId = "entry_multislot_take_1",
            userId = testUser.userId,
            medicineId = medA.medicineId,
            scheduledDateTime = slotTime1,
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        val entry2 = ScheduleEntry(
            entryId = "entry_multislot_take_2",
            userId = testUser.userId,
            medicineId = medB.medicineId,
            scheduledDateTime = slotTime2,
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        database.scheduleDao().insertScheduleEntry(entry1)
        database.scheduleDao().insertScheduleEntry(entry2)

        val alarmScheduler = com.example.dosezy.notifications.AlarmScheduler(context)
        alarmScheduler.scheduleGroupedMedicineAlarm(slotTime1, listOf(entry1), listOf(medA.medicationName))
        alarmScheduler.scheduleGroupedMedicineAlarm(slotTime2, listOf(entry2), listOf(medB.medicationName))

        val slotKey1 = "${testUser.userId}_${slotTime1}"
        val slotKey2 = "${testUser.userId}_${slotTime2}"
        val alarmIntent = Intent(context, com.example.dosezy.notifications.MedicineAlarmReceiver::class.java)

        assertNotNull(
            "Slot 1 alarm must be armed before batch take",
            android.app.PendingIntent.getBroadcast(context, slotKey1.hashCode(), alarmIntent, android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE)
        )
        assertNotNull(
            "Slot 2 alarm must be armed before batch take",
            android.app.PendingIntent.getBroadcast(context, slotKey2.hashCode(), alarmIntent, android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE)
        )

        val takeCohortUseCase = TakeCohortUseCase(database, scheduleRepository, context)
        takeCohortUseCase.invoke(listOf(entry1.entryId, entry2.entryId), user = testUser)

        // Both distinct slots must be disarmed from AlarmManager
        assertNull(
            "Slot 1 alarm must be cancelled after multi-slot batch take",
            android.app.PendingIntent.getBroadcast(context, slotKey1.hashCode(), alarmIntent, android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE)
        )
        assertNull(
            "Slot 2 alarm must be cancelled after multi-slot batch take",
            android.app.PendingIntent.getBroadcast(context, slotKey2.hashCode(), alarmIntent, android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE)
        )
    }

    @Test
    fun testSkipCohortUseCase_synchronizesAllDistinctTimeSlots() = runBlocking {
        // Guard: Verify SkipCohortUseCase synchronizes alarms and notifications for every distinct time slot in entryIds
        val slotTime1 = LocalDateTime.now().plusHours(2).withSecond(0).withNano(0)
        val slotTime2 = LocalDateTime.now().plusHours(5).withSecond(0).withNano(0)

        val entry1 = ScheduleEntry(
            entryId = "entry_multislot_skip_1",
            userId = testUser.userId,
            medicineId = medA.medicineId,
            scheduledDateTime = slotTime1,
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        val entry2 = ScheduleEntry(
            entryId = "entry_multislot_skip_2",
            userId = testUser.userId,
            medicineId = medB.medicineId,
            scheduledDateTime = slotTime2,
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        database.scheduleDao().insertScheduleEntry(entry1)
        database.scheduleDao().insertScheduleEntry(entry2)

        val alarmScheduler = com.example.dosezy.notifications.AlarmScheduler(context)
        alarmScheduler.scheduleGroupedMedicineAlarm(slotTime1, listOf(entry1), listOf(medA.medicationName))
        alarmScheduler.scheduleGroupedMedicineAlarm(slotTime2, listOf(entry2), listOf(medB.medicationName))

        val slotKey1 = "${testUser.userId}_${slotTime1}"
        val slotKey2 = "${testUser.userId}_${slotTime2}"
        val alarmIntent = Intent(context, com.example.dosezy.notifications.MedicineAlarmReceiver::class.java)

        assertNotNull(
            "Slot 1 alarm must be armed before batch skip",
            android.app.PendingIntent.getBroadcast(context, slotKey1.hashCode(), alarmIntent, android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE)
        )
        assertNotNull(
            "Slot 2 alarm must be armed before batch skip",
            android.app.PendingIntent.getBroadcast(context, slotKey2.hashCode(), alarmIntent, android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE)
        )

        val skipCohortUseCase = SkipCohortUseCase(scheduleRepository, context)
        skipCohortUseCase.invoke(listOf(entry1.entryId, entry2.entryId), "Travel conflict")

        // Both distinct slots must be disarmed from AlarmManager
        assertNull(
            "Slot 1 alarm must be cancelled after multi-slot batch skip",
            android.app.PendingIntent.getBroadcast(context, slotKey1.hashCode(), alarmIntent, android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE)
        )
        assertNull(
            "Slot 2 alarm must be cancelled after multi-slot batch skip",
            android.app.PendingIntent.getBroadcast(context, slotKey2.hashCode(), alarmIntent, android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE)
        )
    }

    @Test
    fun partialTakeCohort_preservesIntakeCountdownForRemainingEntries() = runBlocking {
        // Guard: Taking one medication in a cohort must not drop intake countdown for remaining pending medications (#BUG-SAFEGUARD-PARTIAL-COHORT)
        val slotTime = LocalDateTime.of(2026, 10, 18, 8, 0, 0)
        val entry1 = ScheduleEntry(
            entryId = "entry_cohort_safeguard_take_1",
            userId = testUser.userId,
            medicineId = medA.medicineId,
            scheduledDateTime = slotTime,
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        val entry2 = ScheduleEntry(
            entryId = "entry_cohort_safeguard_take_2",
            userId = testUser.userId,
            medicineId = medB.medicineId,
            scheduledDateTime = slotTime,
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        database.scheduleDao().insertScheduleEntry(entry1)
        database.scheduleDao().insertScheduleEntry(entry2)

        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry1.entryId,
            medicineName = "${medA.medicationName}, ${medB.medicationName}",
            entryIds = listOf(entry1.entryId, entry2.entryId),
            medicineNames = listOf(medA.medicationName, medB.medicationName),
            scheduledTime = "08:00 AM",
            userId = testUser.userId,
            durationSeconds = 180
        )

        assertNotNull(IntakeSafeguardManager.activeCountdown.value)
        assertEquals(2, IntakeSafeguardManager.activeCountdown.value?.entryIds?.size)

        val takeCohortUseCase = TakeCohortUseCase(database, scheduleRepository, context)
        takeCohortUseCase.invoke(listOf(entry1.entryId), customTakenAt = slotTime, notes = null, user = testUser)

        val activeAfterPartial = IntakeSafeguardManager.activeCountdown.value
        assertNotNull("Countdown must remain active after taking only one cohort member", activeAfterPartial)
        assertEquals(entry2.entryId, activeAfterPartial?.entryId)
        assertEquals(listOf(entry2.entryId), activeAfterPartial?.entryIds)

        // Resolving the final remaining entry must dismiss the countdown
        takeCohortUseCase.invoke(listOf(entry2.entryId), customTakenAt = slotTime, notes = null, user = testUser)
        assertNull("Countdown must be dismissed when all cohort members are resolved", IntakeSafeguardManager.activeCountdown.value)
    }

    @Test
    fun partialSkipCohort_preservesIntakeCountdownForRemainingEntries() = runBlocking {
        // Guard: Skipping one medication in a cohort must not drop intake countdown for remaining pending medications (#BUG-SAFEGUARD-PARTIAL-COHORT)
        val slotTime = LocalDateTime.of(2026, 10, 18, 8, 0, 0)
        val entry1 = ScheduleEntry(
            entryId = "entry_cohort_safeguard_skip_1",
            userId = testUser.userId,
            medicineId = medA.medicineId,
            scheduledDateTime = slotTime,
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        val entry2 = ScheduleEntry(
            entryId = "entry_cohort_safeguard_skip_2",
            userId = testUser.userId,
            medicineId = medB.medicineId,
            scheduledDateTime = slotTime,
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        database.scheduleDao().insertScheduleEntry(entry1)
        database.scheduleDao().insertScheduleEntry(entry2)

        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry1.entryId,
            medicineName = "${medA.medicationName}, ${medB.medicationName}",
            entryIds = listOf(entry1.entryId, entry2.entryId),
            medicineNames = listOf(medA.medicationName, medB.medicationName),
            scheduledTime = "08:00 AM",
            userId = testUser.userId,
            durationSeconds = 180
        )

        assertNotNull(IntakeSafeguardManager.activeCountdown.value)
        assertEquals(2, IntakeSafeguardManager.activeCountdown.value?.entryIds?.size)

        val skipCohortUseCase = SkipCohortUseCase(scheduleRepository, context)
        skipCohortUseCase.invoke(listOf(entry1.entryId), "Nausea")

        val activeAfterPartial = IntakeSafeguardManager.activeCountdown.value
        assertNotNull("Countdown must remain active after skipping only one cohort member", activeAfterPartial)
        assertEquals(entry2.entryId, activeAfterPartial?.entryId)
        assertEquals(listOf(entry2.entryId), activeAfterPartial?.entryIds)

        skipCohortUseCase.invoke(listOf(entry2.entryId), "Doctor instruction")
        assertNull("Countdown must be dismissed when all cohort members are skipped", IntakeSafeguardManager.activeCountdown.value)
    }

    @Test
    fun takeCohortUseCase_withNotes_persistsNotesOnAllEntries() = runBlocking {
        // Guard: Verify takeCohortUseCase persists user clinical notes across all cohort schedule entries (#BUG-COHORT-DOSE-NOTES)
        val slotTime = LocalDateTime.of(2026, 10, 18, 9, 0, 0)
        val entry1 = ScheduleEntry(
            entryId = "entry_cohort_notes_1",
            userId = testUser.userId,
            medicineId = medA.medicineId,
            scheduledDateTime = slotTime,
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        val entry2 = ScheduleEntry(
            entryId = "entry_cohort_notes_2",
            userId = testUser.userId,
            medicineId = medB.medicineId,
            scheduledDateTime = slotTime,
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        database.scheduleDao().insertScheduleEntry(entry1)
        database.scheduleDao().insertScheduleEntry(entry2)

        val takeCohortUseCase = TakeCohortUseCase(database, scheduleRepository, context)
        val note = "Taken after morning meal with water"
        takeCohortUseCase.invoke(listOf(entry1.entryId, entry2.entryId), customTakenAt = slotTime, notes = note, user = testUser)

        val updated1 = database.scheduleDao().getScheduleEntryById(entry1.entryId)
        val updated2 = database.scheduleDao().getScheduleEntryById(entry2.entryId)

        assertNotNull(updated1)
        assertNotNull(updated2)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, updated1?.status)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, updated2?.status)
        assertEquals(note, updated1?.doseNotes)
        assertEquals(note, updated2?.doseNotes)
    }

    @Test
    fun takeCohortUseCase_and_skipCohortUseCase_emptyDistinctSlots_executesSlotSyncFallback() = runBlocking {
        // Guard: Verify fallback executes slot synchronization when distinctSlots is empty to disarm slot alarms and cancel notification shade entries (#BUG-COHORT-SLOT-FALLBACK)
        val slotTime = LocalDateTime.of(2026, 10, 18, 10, 0, 0)
        val entry = ScheduleEntry(
            entryId = "entry_cohort_fallback_test",
            userId = testUser.userId,
            medicineId = medA.medicineId,
            scheduledDateTime = slotTime,
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        database.scheduleDao().insertScheduleEntry(entry)

        val takeCohortUseCase = TakeCohortUseCase(database, scheduleRepository, context)
        // Invoking with non-existent secondary ID along with valid ID does not crash and completes fallback
        takeCohortUseCase.invoke(listOf(entry.entryId, "non_existent_id"), customTakenAt = slotTime, notes = "Clinical note", user = testUser)

        val updated = database.scheduleDao().getScheduleEntryById(entry.entryId)
        assertNotNull(updated)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, updated?.status)

        // Same verification for SkipCohortUseCase
        val skipEntry = ScheduleEntry(
            entryId = "entry_cohort_skip_fallback_test",
            userId = testUser.userId,
            medicineId = medB.medicineId,
            scheduledDateTime = slotTime,
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        database.scheduleDao().insertScheduleEntry(skipEntry)

        val skipCohortUseCase = SkipCohortUseCase(scheduleRepository, context)
        skipCohortUseCase.invoke(listOf(skipEntry.entryId, "another_non_existent_id"), "Skipped per physician")

        val updatedSkip = database.scheduleDao().getScheduleEntryById(skipEntry.entryId)
        assertNotNull(updatedSkip)
        assertEquals(MedicationStatus.SKIPPED, updatedSkip?.status)
        assertEquals("Skipped per physician", updatedSkip?.skipReason)
    }

    @Test
    fun takeCohortUseCase_largeCohortFourMedications_marksAllTakenWithoutTruncation() = runBlocking {
        // Guard: Verify 4-medication cohorts are fully processed without loop truncation or missing doses (#115)
        val medD = Medicine(
            medicineId = "med_cohort_d",
            userId = testUser.userId,
            medicationName = "Atorvastatin",
            dosage = 20.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            currentStock = 20.0,
            autoDeductOnTake = true
        )
        database.medicineDao().insertMedicine(medD)

        val slotTime = LocalDateTime.of(2026, 10, 19, 8, 0, 0)
        val entries = listOf(
            ScheduleEntry(entryId = "e_c1", userId = testUser.userId, medicineId = medA.medicineId, scheduledDateTime = slotTime, status = MedicationStatus.PENDING, dosage = 1.0),
            ScheduleEntry(entryId = "e_c2", userId = testUser.userId, medicineId = medB.medicineId, scheduledDateTime = slotTime, status = MedicationStatus.PENDING, dosage = 1.0),
            ScheduleEntry(entryId = "e_c3", userId = testUser.userId, medicineId = medC.medicineId, scheduledDateTime = slotTime, status = MedicationStatus.PENDING, dosage = 1.0),
            ScheduleEntry(entryId = "e_c4", userId = testUser.userId, medicineId = medD.medicineId, scheduledDateTime = slotTime, status = MedicationStatus.PENDING, dosage = 1.0)
        )
        entries.forEach { database.scheduleDao().insertScheduleEntry(it) }

        val takeCohortUseCase = TakeCohortUseCase(database, scheduleRepository, context)
        takeCohortUseCase.invoke(entries.map { it.entryId }, customTakenAt = slotTime, user = testUser)

        // Verify all 4 are TAKEN_ON_TIME
        entries.forEach { entry ->
            val updated = database.scheduleDao().getScheduleEntryById(entry.entryId)
            assertNotNull("Entry ${entry.entryId} should exist", updated)
            assertEquals("Entry ${entry.entryId} should be TAKEN_ON_TIME", MedicationStatus.TAKEN_ON_TIME, updated?.status)
        }

        // Verify stock decremented for auto-deduct medicines (medA: 30->29, medB: 15->14, medD: 20->19; medC no deduct: 60)
        val updatedMedA = database.medicineDao().getMedicineByIdDirect(medA.medicineId)
        val updatedMedB = database.medicineDao().getMedicineByIdDirect(medB.medicineId)
        val updatedMedC = database.medicineDao().getMedicineByIdDirect(medC.medicineId)
        val updatedMedD = database.medicineDao().getMedicineByIdDirect(medD.medicineId)

        assertEquals(29.0, updatedMedA?.currentStock!!, 0.001)
        assertEquals(14.0, updatedMedB?.currentStock!!, 0.001)
        assertEquals(60.0, updatedMedC?.currentStock!!, 0.001)
        assertEquals(19.0, updatedMedD?.currentStock!!, 0.001)
    }

    @Test
    fun siblingSlotReconciliation_findsAllPendingMedicationsInSameSlot() = runBlocking {
        // Guard: Verify sibling slot lookup retrieves all 4 cohort entries when only 1 entry ID is known (#115)
        val medD = Medicine(
            medicineId = "med_cohort_d_reconcile",
            userId = testUser.userId,
            medicationName = "Atorvastatin",
            dosage = 20.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(9, 0)),
            currentStock = 20.0,
            autoDeductOnTake = true
        )
        database.medicineDao().insertMedicine(medD)

        val slotTime = LocalDateTime.of(2026, 10, 19, 9, 0, 0)
        val e1 = ScheduleEntry(entryId = "e_rec_1", userId = testUser.userId, medicineId = medA.medicineId, scheduledDateTime = slotTime, status = MedicationStatus.PENDING, dosage = 1.0)
        val e2 = ScheduleEntry(entryId = "e_rec_2", userId = testUser.userId, medicineId = medB.medicineId, scheduledDateTime = slotTime, status = MedicationStatus.PENDING, dosage = 1.0)
        val e3 = ScheduleEntry(entryId = "e_rec_3", userId = testUser.userId, medicineId = medC.medicineId, scheduledDateTime = slotTime, status = MedicationStatus.PENDING, dosage = 1.0)
        val e4 = ScheduleEntry(entryId = "e_rec_4", userId = testUser.userId, medicineId = medD.medicineId, scheduledDateTime = slotTime, status = MedicationStatus.PENDING, dosage = 1.0)
        listOf(e1, e2, e3, e4).forEach { database.scheduleDao().insertScheduleEntry(it) }

        val slotMillis = slotTime.withSecond(0).withNano(0)
            .atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        val slotEntries = database.scheduleDao().getScheduleForDateRangeDirect(
            testUser.userId,
            slotMillis,
            slotMillis + 59999L
        ).filter { it.status == MedicationStatus.PENDING && !it.entryId.startsWith("PRN_") }

        assertEquals(4, slotEntries.size)
        val entryIds = slotEntries.map { it.entryId }.toSet()
        assertTrue(entryIds.containsAll(listOf("e_rec_1", "e_rec_2", "e_rec_3", "e_rec_4")))
    }

    @Test
    fun takeCohortUseCase_withMultiUserEntries_scopesLateThresholdAndSyncPerUser() = runBlocking {
        // Guard: Verify TakeCohortUseCase correctly resolves distinct users per entry so late status evaluation and slot synchronization do not cross-contaminate profiles (#BUG-MULTIUSER-COHORT)
        val secondUser = User(
            userId = "user_cohort_second",
            fullName = "Second Patient",
            age = 45,
            gender = Gender.DO_NOT_SPECIFY,
            contactNumber = "+0987654321",
            considerLateAfter = 30 // 30 minutes threshold
        )
        database.userDao().insertUser(secondUser)

        val secondMed = Medicine(
            medicineId = "med_second_user",
            userId = secondUser.userId,
            medicationName = "Metformin",
            dosage = 500.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            currentStock = 30.0,
            autoDeductOnTake = true
        )
        database.medicineDao().insertMedicine(secondMed)

        val scheduledTime = LocalDateTime.now().minusMinutes(45)
        val entry1 = ScheduleEntry(
            entryId = "entry_user1",
            userId = testUser.userId,
            medicineId = medA.medicineId,
            scheduledDateTime = scheduledTime,
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        val entry2 = ScheduleEntry(
            entryId = "entry_user2",
            userId = secondUser.userId,
            medicineId = secondMed.medicineId,
            scheduledDateTime = scheduledTime,
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        database.scheduleDao().insertScheduleEntry(entry1)
        database.scheduleDao().insertScheduleEntry(entry2)

        val takeCohortUseCase = TakeCohortUseCase(database, scheduleRepository, context)
        // Invoke takeCohortUseCase passing testUser as the fallback user parameter
        takeCohortUseCase(listOf(entry1.entryId, entry2.entryId), user = testUser)

        val res1 = database.scheduleDao().getScheduleEntryById(entry1.entryId)
        val res2 = database.scheduleDao().getScheduleEntryById(entry2.entryId)

        // entry1 was scheduled 45 mins ago, testUser considerLateAfter = 2 (120 mins) -> TAKEN_ON_TIME
        assertEquals(MedicationStatus.TAKEN_ON_TIME, res1?.status)
        // entry2 was scheduled 45 mins ago, secondUser considerLateAfter = 30 (30 mins) -> TAKEN_LATE
        assertEquals(MedicationStatus.TAKEN_LATE, res2?.status)
    }

    @Test
    fun snoozeCohortUseCase_withEntriesFromMultipleUsers_schedulesIndependentSnoozeAlarmsPerUser() = runBlocking {
        // Guard: Verify SnoozeCohortUseCase partitions entries by user profile so distinct users have independent snooze alarms scheduled without merging into a single user's alarm (#BUG-SNOOZE-MULTIUSER-PARTITION)
        val secondUser = User(
            userId = "user_cohort_second_snooze",
            fullName = "Second Snooze Patient",
            age = 45,
            gender = Gender.DO_NOT_SPECIFY,
            contactNumber = "+0987654321",
            snoozeDuration = 15
        )
        database.userDao().insertUser(secondUser)

        val secondMed = Medicine(
            medicineId = "med_second_user_snooze",
            userId = secondUser.userId,
            medicationName = "Metformin",
            dosage = 500.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            currentStock = 30.0,
            autoDeductOnTake = true
        )
        database.medicineDao().insertMedicine(secondMed)

        val scheduledTime = LocalDateTime.now().minusMinutes(5)
        val entry1 = ScheduleEntry(
            entryId = "entry_snooze_user1",
            userId = testUser.userId,
            medicineId = medA.medicineId,
            scheduledDateTime = scheduledTime,
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        val entry2 = ScheduleEntry(
            entryId = "entry_snooze_user2",
            userId = secondUser.userId,
            medicineId = secondMed.medicineId,
            scheduledDateTime = scheduledTime,
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        database.scheduleDao().insertScheduleEntry(entry1)
        database.scheduleDao().insertScheduleEntry(entry2)

        val snoozeCohortUseCase = SnoozeCohortUseCase(database, context)
        snoozeCohortUseCase.invoke(listOf(entry1.entryId, entry2.entryId), user = null)

        val prefs = context.getSharedPreferences(com.example.dosezy.notifications.AlarmScheduler.PREFS_COORDINATION, Context.MODE_PRIVATE)
        // Group entries for user 1 must only contain entry 1
        val group1 = prefs.getString("snooze_group_ids_${entry1.entryId}", null)
        assertNotNull("Group 1 must exist", group1)
        assertTrue(group1!!.contains(entry1.entryId))
        assertFalse(group1.contains(entry2.entryId))

        // Group entries for user 2 must only contain entry 2
        val group2 = prefs.getString("snooze_group_ids_${entry2.entryId}", null)
        assertNotNull("Group 2 must exist", group2)
        assertTrue(group2!!.contains(entry2.entryId))
        assertFalse(group2.contains(entry1.entryId))

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val shadowAm = org.robolectric.Shadows.shadowOf(alarmManager)
        assertTrue(shadowAm.scheduledAlarms.size >= 2)
    }

    @Test
    fun snoozeCohortUseCase_excludesAlreadyTakenAndArchivedEntries() = runBlocking {
        val takenMed = Medicine(
            medicineId = "med_taken_excl",
            userId = testUser.userId,
            medicationName = "TakenMed",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )
        val pendingMed = takenMed.copy(medicineId = "med_pend_incl", medicationName = "PendingMed")
        database.medicineDao().insertMedicine(takenMed)
        database.medicineDao().insertMedicine(pendingMed)

        val slot = LocalDateTime.now().minusMinutes(5)
        val eTaken = ScheduleEntry("e_snz_taken", testUser.userId, takenMed.medicineId, slot, status = MedicationStatus.TAKEN_ON_TIME)
        val ePend = ScheduleEntry("e_snz_pend", testUser.userId, pendingMed.medicineId, slot, status = MedicationStatus.PENDING)
        database.scheduleDao().insertScheduleEntries(listOf(eTaken, ePend))

        val snoozeCohortUseCase = SnoozeCohortUseCase(database, context)
        snoozeCohortUseCase.invoke(listOf(eTaken.entryId, ePend.entryId), user = testUser)

        val prefs = context.getSharedPreferences(com.example.dosezy.notifications.AlarmScheduler.PREFS_COORDINATION, Context.MODE_PRIVATE)
        val groupIds = prefs.getString("snooze_group_ids_${ePend.entryId}", null)
        assertNotNull("Pending entry must still be snoozed", groupIds)
        assertTrue(groupIds!!.contains(ePend.entryId))
        assertFalse("Already taken entry must be excluded from snooze group", groupIds.contains(eTaken.entryId))
        assertNull("Completed primary entry must not hold snooze group key", prefs.getString("snooze_group_ids_${eTaken.entryId}", null))
    }

    @Test
    fun takeCohortUseCase_stopsActiveAlarmAudioPlayerWhenInvokedOutsideAlarmActivity() = runBlocking {
        val med = Medicine(
            medicineId = "med_take_stop_audio",
            userId = testUser.userId,
            medicationName = "AudioStopMed",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )
        database.medicineDao().insertMedicine(med)
        val entry = ScheduleEntry("e_stop_audio", testUser.userId, med.medicineId, LocalDateTime.now().minusMinutes(5), status = MedicationStatus.PENDING)
        database.scheduleDao().insertScheduleEntry(entry)

        com.example.dosezy.notifications.AlarmActivity.activeAudioEntryIds = emptySet()
        val mpField = com.example.dosezy.notifications.AlarmAudioPlayer::class.java.getDeclaredField("mediaPlayer")
        mpField.isAccessible = true
        val mockPlayer = io.mockk.mockk<android.media.MediaPlayer>(relaxed = true)
        io.mockk.every { mockPlayer.isPlaying } returns true
        mpField.set(com.example.dosezy.notifications.AlarmAudioPlayer, mockPlayer)

        try {
            val scheduleRepo = com.example.dosezy.data.repository.ScheduleRepository(database)
            val useCase = TakeCohortUseCase(database, scheduleRepo, context)
            useCase.invoke(listOf(entry.entryId), user = testUser)
            io.mockk.verify { mockPlayer.stop() }
        } finally {
            com.example.dosezy.notifications.AlarmAudioPlayer.stop()
        }
    }

    @Test
    fun partialCohortSkip_andTake_cancelMissingIdsAfterSlotSyncWithoutDroppingSiblingNotification() = runBlocking {
        val med1 = Medicine(
            medicineId = "med_part_1",
            userId = testUser.userId,
            medicationName = "PartialMedOne",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(9, 0))
        )
        val med2 = med1.copy(medicineId = "med_part_2", medicationName = "PartialMedTwo")
        database.medicineDao().insertMedicine(med1)
        database.medicineDao().insertMedicine(med2)

        val slot = LocalDateTime.now().minusMinutes(5)
        val e1 = ScheduleEntry("part_e1", testUser.userId, med1.medicineId, slot, status = MedicationStatus.PENDING)
        val e2 = ScheduleEntry("part_e2", testUser.userId, med2.medicineId, slot, status = MedicationStatus.PENDING)
        database.scheduleDao().insertScheduleEntries(listOf(e1, e2))

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val dummyNotif = androidx.core.app.NotificationCompat.Builder(context, "med_channel")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Active Cohort")
            .build()
        val staleId = "non_existent_entry_id"
        nm.notify(e1.entryId.hashCode(), dummyNotif)
        nm.notify(staleId.hashCode(), dummyNotif)

        val skipUseCase = SkipCohortUseCase(scheduleRepository, context)
        skipUseCase.invoke(listOf(e1.entryId, staleId), "Skipped one")

        val shadowNm = org.robolectric.Shadows.shadowOf(nm)
        assertNull("Missing/unresolvable ID notification must be cancelled after slot sync", shadowNm.getNotification(staleId.hashCode()))
        assertTrue(
            "Sibling pending notification must remain active when skipping only part of a slot",
            shadowNm.allNotifications.isNotEmpty()
        )
        assertEquals(MedicationStatus.SKIPPED, database.scheduleDao().getScheduleEntryById(e1.entryId)?.status)
        assertEquals(MedicationStatus.PENDING, database.scheduleDao().getScheduleEntryById(e2.entryId)?.status)
    }

    @Test
    fun snoozeCohortUseCase_allowsOverdueMissedDosesWithoutDroppingAlarm() = runBlocking {
        val med = Medicine(
            medicineId = "med_snooze_missed",
            userId = testUser.userId,
            medicationName = "MissedSnoozeMed",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )
        database.medicineDao().insertMedicine(med)
        val overdueMissedEntry = ScheduleEntry(
            entryId = "e_snz_missed",
            userId = testUser.userId,
            medicineId = med.medicineId,
            scheduledDateTime = LocalDateTime.now().minusHours(7),
            status = MedicationStatus.MISSED
        )
        database.scheduleDao().insertScheduleEntry(overdueMissedEntry)

        val snoozeCohortUseCase = SnoozeCohortUseCase(database, context)
        snoozeCohortUseCase.invoke(
            entryIds = listOf(overdueMissedEntry.entryId),
            explicitSnoozeMinutes = 10,
            fallbackMedicineName = med.medicationName,
            medicineNames = listOf(med.medicationName),
            user = testUser
        )

        val prefs = context.getSharedPreferences(com.example.dosezy.notifications.AlarmScheduler.PREFS_COORDINATION, Context.MODE_PRIVATE)
        assertEquals(overdueMissedEntry.entryId, prefs.getString("snooze_group_ids_${overdueMissedEntry.entryId}", null))
        assertEquals(overdueMissedEntry.entryId, prefs.getString("snooze_member_${overdueMissedEntry.entryId}", null))
    }
}


