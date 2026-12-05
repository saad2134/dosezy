/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy

import android.content.Context
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.dao.MedicineDao
import com.example.dosezy.data.dao.ScheduleDao
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.ScheduleEffectiveDate
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.repository.MedicineRepository
import com.example.dosezy.data.repository.ScheduleRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

class MedicineRepositoryAlarmLifecycleTest {

    private fun createMockDatabase(medicineDao: MedicineDao, scheduleDao: ScheduleDao): DosezyDatabase {
        val database = mockk<DosezyDatabase>(relaxed = true)
        every { database.medicineDao() } returns medicineDao
        every { database.scheduleDao() } returns scheduleDao
        // Guard: Return synchronous direct executor to allow Room's withTransaction to execute on mock database without hanging (#BUG-MOCK-TRANSACTION-EXECUTOR)
        every { database.transactionExecutor } returns java.util.concurrent.Executor { it.run() }
        return database
    }

    @Test
    fun updateMedicine_whenScheduleChanges_cancelsAlarmsBEFOREDeletingUntakenEntries() = runBlocking {
        val medicineDao = mockk<MedicineDao>(relaxed = true)
        val scheduleDao = mockk<ScheduleDao>(relaxed = true)
        val database = createMockDatabase(medicineDao, scheduleDao)
        val scheduleRepository = mockk<ScheduleRepository>(relaxed = true)
        val context = mockk<Context>(relaxed = true)

        val medId = "med_test_1"
        val userId = "user_test_1"

        // Existing medicine scheduled at 08:00
        val oldMedicine = Medicine(
            medicineId = medId,
            userId = userId,
            medicationName = "Aspirin",
            dosage = 1.0,
            dosageUnit = com.example.dosezy.data.model.DosageUnit.TABLET,
            frequency = Frequency(pattern = FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            startDate = LocalDate.now(),
            timesPerDay = 1
        )

        // Updated medicine changed to 09:00
        val updatedMedicine = oldMedicine.copy(
            scheduledTimes = listOf(LocalTime.of(9, 0))
        )

        coEvery { medicineDao.getMedicineByIdDirect(medId) } returns oldMedicine

        val repository = MedicineRepository(database, scheduleRepository, context)
        repository.updateMedicine(updatedMedicine)

        // Verify CRITICAL order to prevent orphaned alarms (Issue #87):
        // 1. cancelAlarmsForMedicine MUST be called first while old entries still exist in DB
        // 2. deleteUntakenScheduleEntriesFrom deletes old entries
        // 3. insertScheduleEntries inserts new 09:00 entries
        // 4. rescheduleAllAlarms re-arms the active alarms
        coVerifyOrder {
            scheduleRepository.cancelAlarmsForMedicine(medId, any())
            scheduleDao.deleteUntakenScheduleEntriesFrom(medId, any())
            scheduleDao.insertScheduleEntries(any())
            scheduleRepository.rescheduleAllAlarms(userId, any())
        }
    }

    @Test
    fun updateMedicine_whenScheduleUnchanged_reschedulesWithoutDeletingEntries() = runBlocking {
        val medicineDao = mockk<MedicineDao>(relaxed = true)
        val scheduleDao = mockk<ScheduleDao>(relaxed = true)
        val database = createMockDatabase(medicineDao, scheduleDao)
        val scheduleRepository = mockk<ScheduleRepository>(relaxed = true)
        val context = mockk<Context>(relaxed = true)

        val medId = "med_test_2"
        val userId = "user_test_2"

        val oldMedicine = Medicine(
            medicineId = medId,
            userId = userId,
            medicationName = "Aspirin",
            dosage = 1.0,
            dosageUnit = com.example.dosezy.data.model.DosageUnit.TABLET,
            frequency = Frequency(pattern = FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            startDate = LocalDate.now(),
            timesPerDay = 1,
            notes = "Take with water"
        )

        // Only notes updated, scheduledTimes / dates remain identical
        val updatedMedicine = oldMedicine.copy(
            notes = "Take with food and water"
        )

        coEvery { medicineDao.getMedicineByIdDirect(medId) } returns oldMedicine

        val repository = MedicineRepository(database, scheduleRepository, context)
        repository.updateMedicine(updatedMedicine)

        // Entries must NOT be deleted when schedule didn't change
        coVerify(exactly = 0) { scheduleDao.deleteUntakenScheduleEntriesFrom(any(), any()) }
        coVerify(exactly = 0) { scheduleDao.insertScheduleEntries(any()) }

        // Alarms are refreshed with the new metadata
        coVerify(exactly = 1) { scheduleRepository.rescheduleAllAlarms(userId, any()) }
    }

    @Test
    fun updateMedicine_whenScheduleChanges_clampsCutoffToStartOfToday_preventingDeletionOfYesterdayDoses() = runBlocking {
        val medicineDao = mockk<MedicineDao>(relaxed = true)
        val scheduleDao = mockk<ScheduleDao>(relaxed = true)
        val database = createMockDatabase(medicineDao, scheduleDao)
        val scheduleRepository = mockk<ScheduleRepository>(relaxed = true)
        val context = mockk<Context>(relaxed = true)

        val medId = "med_test_cutoff"
        val userId = "user_test_cutoff"

        val oldMedicine = Medicine(
            medicineId = medId,
            userId = userId,
            medicationName = "Metformin",
            dosage = 500.0,
            dosageUnit = com.example.dosezy.data.model.DosageUnit.MG,
            frequency = Frequency(pattern = FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            startDate = LocalDate.now(),
            timesPerDay = 1
        )

        val updatedMedicine = oldMedicine.copy(
            scheduledTimes = listOf(LocalTime.of(12, 0))
        )

        coEvery { medicineDao.getMedicineByIdDirect(medId) } returns oldMedicine

        val cutoffSlot = slot<Long>()
        coEvery { scheduleDao.deleteUntakenScheduleEntriesFrom(medId, capture(cutoffSlot)) } returns Unit

        val repository = MedicineRepository(database, scheduleRepository, context)
        repository.updateMedicine(updatedMedicine)

        val startOfTodayMillis = LocalDate.now().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        assertTrue("Cutoff timestamp must never precede the start of today to protect yesterday's untaken doses", cutoffSlot.captured >= startOfTodayMillis)
    }

    @Test
    fun updateMedicine_whenEffectiveDateTomorrow_deletesUntakenEntriesFromTomorrowStartAndGeneratesFromTomorrow() = runBlocking {
        val medicineDao = mockk<MedicineDao>(relaxed = true)
        val scheduleDao = mockk<ScheduleDao>(relaxed = true)
        val database = createMockDatabase(medicineDao, scheduleDao)
        val scheduleRepository = mockk<ScheduleRepository>(relaxed = true)
        val context = mockk<Context>(relaxed = true)

        val medId = "med_test_tomorrow"
        val userId = "user_test_tomorrow"

        val oldMedicine = Medicine(
            medicineId = medId,
            userId = userId,
            medicationName = "Lisinopril",
            dosage = 10.0,
            dosageUnit = com.example.dosezy.data.model.DosageUnit.MG,
            frequency = Frequency(pattern = FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            startDate = LocalDate.now(),
            timesPerDay = 1
        )

        val updatedMedicine = oldMedicine.copy(
            scheduledTimes = listOf(LocalTime.of(20, 0))
        )

        coEvery { medicineDao.getMedicineByIdDirect(medId) } returns oldMedicine

        val cutoffSlot = slot<Long>()
        val insertedEntriesSlot = slot<List<ScheduleEntry>>()
        coEvery { scheduleDao.deleteUntakenScheduleEntriesFrom(medId, capture(cutoffSlot)) } returns Unit
        coEvery { scheduleDao.insertScheduleEntries(capture(insertedEntriesSlot)) } returns Unit

        val repository = MedicineRepository(database, scheduleRepository, context)
        repository.updateMedicine(updatedMedicine, ScheduleEffectiveDate.TOMORROW)

        val tomorrowStart = LocalDate.now().plusDays(1).atStartOfDay()
        val tomorrowStartMillis = tomorrowStart.atZone(ZoneOffset.UTC).toInstant().toEpochMilli()

        assertTrue("Cutoff timestamp must be at or after tomorrow 00:00:00 to keep today's schedule intact", cutoffSlot.captured >= tomorrowStartMillis)
        assertTrue("All inserted entries must be for tomorrow or future dates", insertedEntriesSlot.captured.all { !it.scheduledDateTime.isBefore(tomorrowStart) })
    }

    @Test
    fun updateMedicine_whenEffectiveDateToday_deletesUntakenEntriesFromStartOfToday() = runBlocking {
        val medicineDao = mockk<MedicineDao>(relaxed = true)
        val scheduleDao = mockk<ScheduleDao>(relaxed = true)
        val database = createMockDatabase(medicineDao, scheduleDao)
        val scheduleRepository = mockk<ScheduleRepository>(relaxed = true)
        val context = mockk<Context>(relaxed = true)

        val medId = "med_test_today"
        val userId = "user_test_today"

        val oldMedicine = Medicine(
            medicineId = medId,
            userId = userId,
            medicationName = "Lisinopril",
            dosage = 10.0,
            dosageUnit = com.example.dosezy.data.model.DosageUnit.MG,
            frequency = Frequency(pattern = FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            startDate = LocalDate.now(),
            timesPerDay = 1
        )

        val updatedMedicine = oldMedicine.copy(
            scheduledTimes = listOf(LocalTime.of(20, 0))
        )

        coEvery { medicineDao.getMedicineByIdDirect(medId) } returns oldMedicine

        val cutoffSlot = slot<Long>()
        coEvery { scheduleDao.deleteUntakenScheduleEntriesFrom(medId, capture(cutoffSlot)) } returns Unit

        val repository = MedicineRepository(database, scheduleRepository, context)
        repository.updateMedicine(updatedMedicine, ScheduleEffectiveDate.TODAY)

        val nowFloorMillis = java.time.LocalDateTime.now().minusMinutes(16).atZone(ZoneOffset.UTC).toInstant().toEpochMilli()
        assertTrue(
            "Cutoff timestamp for TODAY must preserve earlier MISSED/overdue doses via ~15m cutoff rather than deleting from 00:00",
            cutoffSlot.captured >= nowFloorMillis
        )
    }

    @Test
    fun bug31_archiveAndDeleteMedicine_resyncsDueCohortSiblingNotifications() = runBlocking {
        val medicineDao = mockk<MedicineDao>(relaxed = true)
        val scheduleDao = mockk<ScheduleDao>(relaxed = true)
        val database = createMockDatabase(medicineDao, scheduleDao)
        val scheduleRepository = mockk<ScheduleRepository>(relaxed = true)
        val context = mockk<Context>(relaxed = true)

        val today = LocalDate.now()
        val dueSlot = today.atTime(0, 1)
        val med = Medicine(
            medicineId = "med_cohort_victim",
            userId = "user_cohort",
            medicationName = "CohortVictim",
            dosage = 1.0,
            dosageUnit = com.example.dosezy.data.model.DosageUnit.TABLET,
            frequency = Frequency(pattern = FrequencyPattern.DAILY),
            scheduledTimes = listOf(dueSlot.toLocalTime()),
            startDate = today,
            timesPerDay = 1
        )
        val dueEntry = ScheduleEntry(
            entryId = "entry_due_slot",
            userId = "user_cohort",
            medicineId = med.medicineId,
            scheduledDateTime = dueSlot,
            status = com.example.dosezy.data.model.MedicationStatus.PENDING
        )
        coEvery { scheduleDao.getScheduleEntriesByMedicine(med.medicineId) } returns listOf(dueEntry)

        val repository = MedicineRepository(database, scheduleRepository, context)
        repository.archiveMedicine(med)
        coVerify { scheduleRepository.resyncDueCohortNotificationsForSlots("user_cohort", listOf(dueSlot), context) }

        repository.deleteMedicinePermanently(med)
        coVerify(exactly = 2) { scheduleRepository.resyncDueCohortNotificationsForSlots("user_cohort", listOf(dueSlot), context) }
    }

    @Test
    fun updateMedicine_tomorrow_scopesCancelFromTomorrowAndPreservesToday() = runBlocking {
        val medicineDao = mockk<MedicineDao>(relaxed = true)
        val scheduleDao = mockk<ScheduleDao>(relaxed = true)
        val database = createMockDatabase(medicineDao, scheduleDao)
        val scheduleRepository = mockk<ScheduleRepository>(relaxed = true)
        val context = mockk<Context>(relaxed = true)

        val medId = "med_tomorrow_scope"
        val userId = "user_tomorrow_scope"
        val oldMed = Medicine(
            medicineId = medId,
            userId = userId,
            medicationName = "Metformin",
            dosage = 500.0,
            dosageUnit = com.example.dosezy.data.model.DosageUnit.MG,
            frequency = Frequency(pattern = FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            startDate = LocalDate.now(),
            timesPerDay = 1
        )
        val updatedMed = oldMed.copy(scheduledTimes = listOf(LocalTime.of(9, 0)))
        coEvery { medicineDao.getMedicineByIdDirect(medId) } returns oldMed

        val repository = MedicineRepository(database, scheduleRepository, context)
        repository.updateMedicineWithAlarms(updatedMed, context, ScheduleEffectiveDate.TOMORROW)

        val expectedTomorrowStart = LocalDate.now().plusDays(1).atStartOfDay()
        coVerify(exactly = 1) {
            scheduleRepository.cancelAlarmsForMedicine(medId, context, expectedTomorrowStart)
        }
        // 2-arg full cancelAlarmsForMedicine must NOT be invoked when TOMORROW is chosen
        coVerify(exactly = 0) {
            scheduleRepository.cancelAlarmsForMedicine(medId, context)
        }
    }

    @Test
    fun refillMedicineStock_readsFreshEntityAndAppliesRounding() = runBlocking {
        val medicineDao = mockk<MedicineDao>(relaxed = true)
        val scheduleDao = mockk<ScheduleDao>(relaxed = true)
        val database = createMockDatabase(medicineDao, scheduleDao)
        val scheduleRepository = mockk<ScheduleRepository>(relaxed = true)
        val context = mockk<Context>(relaxed = true)

        val medId = "med_refill_atomic"
        val freshMed = Medicine(
            medicineId = medId,
            userId = "u_refill",
            medicationName = "Solution",
            dosage = 0.1,
            dosageUnit = com.example.dosezy.data.model.DosageUnit.ML,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            currentStock = 0.1,
            refillThreshold = 0.2
        )
        coEvery { medicineDao.getMedicineByIdDirect(medId) } returns freshMed

        val updatedSlot = slot<Medicine>()
        coEvery { medicineDao.updateMedicine(capture(updatedSlot)) } returns Unit

        val repository = MedicineRepository(database, scheduleRepository, context)
        val result = repository.refillMedicineStock(medId, 0.2)

        assertTrue(result == 0.3)
        assertTrue(updatedSlot.isCaptured && updatedSlot.captured.currentStock == 0.3)
    }

    @Test
    fun updateMedicine_scheduleChanged_cancelsAlarmsBeforeAtomicDbUpdate() = runBlocking {
        val medicineDao = mockk<MedicineDao>(relaxed = true)
        val scheduleDao = mockk<ScheduleDao>(relaxed = true)
        val database = createMockDatabase(medicineDao, scheduleDao)
        val scheduleRepository = mockk<ScheduleRepository>(relaxed = true)
        val context = mockk<Context>(relaxed = true)

        val medId = "med_atomic_order"
        val oldMed = Medicine(
            medicineId = medId,
            userId = "u_ord",
            medicationName = "Metformin",
            dosage = 500.0,
            dosageUnit = com.example.dosezy.data.model.DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            startDate = LocalDate.now()
        )
        val newMed = oldMed.copy(scheduledTimes = listOf(LocalTime.of(9, 0)))
        coEvery { medicineDao.getMedicineByIdDirect(medId) } returns oldMed

        val repository = MedicineRepository(database, scheduleRepository, context)
        repository.updateMedicine(newMed, ScheduleEffectiveDate.TODAY)

        coVerifyOrder {
            scheduleRepository.cancelAlarmsForMedicine(medId, context)
            medicineDao.updateMedicine(newMed)
            scheduleDao.deleteUntakenScheduleEntriesFrom(medId, any())
            scheduleDao.insertScheduleEntries(any())
        }
    }

    @Test
    fun updateMedicine_effectiveToday_preservesEarlierMissedAndOverduePendingSlotsViaCutoff() = runBlocking {
        val medicineDao = mockk<MedicineDao>(relaxed = true)
        val scheduleDao = mockk<ScheduleDao>(relaxed = true)
        val database = createMockDatabase(medicineDao, scheduleDao)
        val scheduleRepository = mockk<ScheduleRepository>(relaxed = true)
        val context = mockk<Context>(relaxed = true)

        val medId = "med_cutoff_check"
        val now = java.time.LocalDateTime.now().withSecond(0).withNano(0)
        val todayStart = java.time.LocalDate.now().atStartOfDay()
        val oldMed = Medicine(
            medicineId = medId,
            userId = "u_cut",
            medicationName = "Ibuprofen",
            dosage = 200.0,
            dosageUnit = com.example.dosezy.data.model.DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            startDate = java.time.LocalDate.now()
        )
        coEvery { medicineDao.getMedicineByIdDirect(medId) } returns oldMed
        val deletedCutoffSlot = slot<Long>()
        coEvery { scheduleDao.deleteUntakenScheduleEntriesFrom(medId, capture(deletedCutoffSlot)) } returns Unit

        val repository = MedicineRepository(database, scheduleRepository, context)
        repository.updateMedicine(oldMed.copy(dosage = 400.0), ScheduleEffectiveDate.TODAY)

        val expectedCutoffFloorMillis = now.minusMinutes(16).atZone(ZoneOffset.UTC).toInstant().toEpochMilli()
        val midnightMillis = todayStart.atZone(ZoneOffset.UTC).toInstant().toEpochMilli()
        assertTrue(
            "deleteUntakenScheduleEntriesFrom must use ~15m cutoff rather than midnight ($midnightMillis)",
            deletedCutoffSlot.captured >= expectedCutoffFloorMillis
        )
    }
}

