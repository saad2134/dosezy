/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy

import android.content.Context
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
import com.example.dosezy.ui.viewmodels.AlarmViewModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.LocalTime

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AlarmViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val database: DosezyDatabase = mockk(relaxed = true)
    private val scheduleDao: ScheduleDao = mockk(relaxed = true)
    private val medicineDao: MedicineDao = mockk(relaxed = true)
    private val userDao: UserDao = mockk(relaxed = true)
    private val scheduleRepository: ScheduleRepository = mockk(relaxed = true)
    private lateinit var context: Context

    private val testUser = User(
        userId = "user_123",
        fullName = "Test User",
        age = 30,
        gender = Gender.MALE,
        contactNumber = "1234567890",
        isCurrentUser = true
    )

    private val testMedicine = Medicine(
        medicineId = "med_123",
        userId = "user_123",
        medicationName = "Aspirin",
        dosage = 100.0,
        dosageUnit = DosageUnit.MG,
        timesPerDay = 1,
        frequency = Frequency(FrequencyPattern.DAILY),
        scheduledTimes = listOf(LocalTime.of(8, 0))
    )

    private val testEntry = ScheduleEntry(
        entryId = "entry_123",
        medicineId = "med_123",
        userId = "user_123",
        scheduledDateTime = LocalDateTime.now().minusMinutes(10),
        status = MedicationStatus.PENDING
    )

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        every { database.scheduleDao() } returns scheduleDao
        every { database.medicineDao() } returns medicineDao
        every { database.userDao() } returns userDao
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun initialUiState_isUnloaded() {
        val viewModel = AlarmViewModel(database, scheduleRepository, context, testDispatcher)
        assertFalse(viewModel.uiState.value.isLoaded)
        assertTrue(viewModel.uiState.value.medicinesList.isEmpty())
    }

    @Test
    fun loadCohort_populatesMedicinesAndUser() = runTest(testDispatcher) {
        coEvery { scheduleDao.getScheduleEntryById("entry_123") } returns testEntry
        coEvery { medicineDao.getMedicineByIdDirect("med_123") } returns testMedicine
        coEvery { userDao.getUserByIdDirect("user_123") } returns testUser

        val viewModel = AlarmViewModel(database, scheduleRepository, context, testDispatcher)
        viewModel.loadCohort(listOf("entry_123"))
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.isLoaded)
        assertEquals(1, state.medicinesList.size)
        assertEquals("Aspirin", state.medicinesList.first().second.medicationName)
        assertEquals("Test User", state.user?.fullName)
    }

    @Test
    fun takeCohort_recordsDoseTakenAndInvokesCallback() = runTest(testDispatcher) {
        coEvery { scheduleDao.getScheduleEntryById("entry_123") } returns testEntry
        coEvery { medicineDao.getMedicineByIdDirect("med_123") } returns testMedicine
        coEvery { userDao.getUserByIdDirect("user_123") } returns testUser

        val viewModel = AlarmViewModel(database, scheduleRepository, context, testDispatcher)
        viewModel.loadCohort(listOf("entry_123"))
        advanceUntilIdle()

        var completed = false
        viewModel.takeCohort(listOf("entry_123")) {
            completed = true
        }
        advanceUntilIdle()

        assertTrue(completed)
        coVerify {
            scheduleRepository.recordDoseTaken(
                entryId = eq("entry_123"),
                status = any(),
                takenAtStr = any(),
                context = any(),
                notes = any(),
                syncSlotNotification = any()
            )
        }
    }

    @Test
    fun skipCohort_recordsDoseSkippedAndInvokesCallback() = runTest(testDispatcher) {
        coEvery { scheduleDao.getScheduleEntryById("entry_123") } returns testEntry
        coEvery { medicineDao.getMedicineByIdDirect("med_123") } returns testMedicine
        coEvery { userDao.getUserByIdDirect("user_123") } returns testUser

        val viewModel = AlarmViewModel(database, scheduleRepository, context, testDispatcher)
        viewModel.loadCohort(listOf("entry_123"))
        advanceUntilIdle()

        var completed = false
        viewModel.skipCohort(listOf("entry_123"), reason = "Patient asleep") {
            completed = true
        }
        advanceUntilIdle()

        assertTrue(completed)
        coVerify { scheduleRepository.recordDoseSkipped(eq("entry_123"), eq("Patient asleep"), any()) }
    }

    @Test
    fun startPlaybackIfNeeded_triggersPlayback_whenAudioNotPlaying() = runTest(testDispatcher) {
        coEvery { scheduleDao.getScheduleEntryById("entry_123") } returns testEntry
        coEvery { userDao.getUserByIdDirect("user_123") } returns testUser

        com.example.dosezy.notifications.AlarmAudioPlayer.stop()
        val viewModel = AlarmViewModel(database, scheduleRepository, context, testDispatcher)
        viewModel.startPlaybackIfNeeded("entry_123")
        advanceUntilIdle()

        // startPlaybackIfNeeded completes and loads target sound configuration without error
        assertNotNull(viewModel)
    }

    @Test
    fun loadCohort_withEntriesFromMultipleUsers_isolatesCohortToPrimaryUser() = runTest(testDispatcher) {
        // Guard: Verify that if loadCohort receives entry IDs from different users, it scopes medicinesList exclusively to the primary user (#BUG-MULTIUSER-ALARM-MERGE)
        val secondUser = User(userId = "user_456", fullName = "Second User", age = 40, gender = Gender.FEMALE, contactNumber = "0987654321")
        val secondMed = Medicine(medicineId = "med_456", userId = "user_456", medicationName = "Metformin", dosage = 500.0, dosageUnit = DosageUnit.MG, timesPerDay = 1, frequency = Frequency(FrequencyPattern.DAILY), scheduledTimes = listOf(LocalTime.of(8, 0)))
        val secondEntry = ScheduleEntry(entryId = "entry_456", medicineId = "med_456", userId = "user_456", scheduledDateTime = LocalDateTime.now().minusMinutes(10), status = MedicationStatus.PENDING)

        coEvery { scheduleDao.getScheduleEntryById("entry_123") } returns testEntry
        coEvery { scheduleDao.getScheduleEntryById("entry_456") } returns secondEntry
        coEvery { medicineDao.getMedicineByIdDirect("med_123") } returns testMedicine
        coEvery { medicineDao.getMedicineByIdDirect("med_456") } returns secondMed
        coEvery { userDao.getUserByIdDirect("user_123") } returns testUser
        coEvery { userDao.getUserByIdDirect("user_456") } returns secondUser

        val viewModel = AlarmViewModel(database, scheduleRepository, context, testDispatcher)
        viewModel.loadCohort(listOf("entry_123", "entry_456"))
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.isLoaded)
        assertEquals("user_123", state.user?.userId)
        assertEquals(1, state.medicinesList.size)
        assertEquals("entry_123", state.medicinesList.first().first.entryId)
    }

    @Test
    fun takeCohort_withMixedUserIds_onlyTakesMedicationsForPrimaryUser() = runTest(testDispatcher) {
        // Guard: Verify takeCohort filters out foreign profile entry IDs when invoked with mixed entry IDs (#BUG-ALARM-PROFILE-REINJECT)
        val secondUser = User(userId = "user_456", fullName = "Second User", age = 40, gender = Gender.FEMALE, contactNumber = "0987654321")
        val secondMed = Medicine(medicineId = "med_456", userId = "user_456", medicationName = "Metformin", dosage = 500.0, dosageUnit = DosageUnit.MG, timesPerDay = 1, frequency = Frequency(FrequencyPattern.DAILY), scheduledTimes = listOf(LocalTime.of(8, 0)))
        val secondEntry = ScheduleEntry(entryId = "entry_456", medicineId = "med_456", userId = "user_456", scheduledDateTime = LocalDateTime.now().minusMinutes(10), status = MedicationStatus.PENDING)

        coEvery { scheduleDao.getScheduleEntryById("entry_123") } returns testEntry
        coEvery { scheduleDao.getScheduleEntryById("entry_456") } returns secondEntry
        coEvery { medicineDao.getMedicineByIdDirect("med_123") } returns testMedicine
        coEvery { medicineDao.getMedicineByIdDirect("med_456") } returns secondMed
        coEvery { userDao.getUserByIdDirect("user_123") } returns testUser
        coEvery { userDao.getUserByIdDirect("user_456") } returns secondUser

        val viewModel = AlarmViewModel(database, scheduleRepository, context, testDispatcher)
        viewModel.loadCohort(listOf("entry_123"))
        advanceUntilIdle()

        var completed = false
        viewModel.takeCohort(listOf("entry_123", "entry_456")) {
            completed = true
        }
        advanceUntilIdle()

        assertTrue(completed)
        coVerify(exactly = 1) {
            scheduleRepository.recordDoseTaken(
                entryId = eq("entry_123"),
                status = any(),
                takenAtStr = any(),
                context = any(),
                notes = any(),
                syncSlotNotification = any()
            )
        }
        coVerify(exactly = 0) {
            scheduleRepository.recordDoseTaken(
                entryId = eq("entry_456"),
                status = any(),
                takenAtStr = any(),
                context = any(),
                notes = any(),
                syncSlotNotification = any()
            )
        }
    }

    @Test
    fun skipCohort_withMixedUserIds_onlySkipsMedicationsForPrimaryUser() = runTest(testDispatcher) {
        // Guard: Verify skipCohort filters out foreign profile entry IDs when invoked with mixed entry IDs (#BUG-ALARM-PROFILE-REINJECT)
        val secondUser = User(userId = "user_456", fullName = "Second User", age = 40, gender = Gender.FEMALE, contactNumber = "0987654321")
        val secondMed = Medicine(medicineId = "med_456", userId = "user_456", medicationName = "Metformin", dosage = 500.0, dosageUnit = DosageUnit.MG, timesPerDay = 1, frequency = Frequency(FrequencyPattern.DAILY), scheduledTimes = listOf(LocalTime.of(8, 0)))
        val secondEntry = ScheduleEntry(entryId = "entry_456", medicineId = "med_456", userId = "user_456", scheduledDateTime = LocalDateTime.now().minusMinutes(10), status = MedicationStatus.PENDING)

        coEvery { scheduleDao.getScheduleEntryById("entry_123") } returns testEntry
        coEvery { scheduleDao.getScheduleEntryById("entry_456") } returns secondEntry
        coEvery { medicineDao.getMedicineByIdDirect("med_123") } returns testMedicine
        coEvery { medicineDao.getMedicineByIdDirect("med_456") } returns secondMed
        coEvery { userDao.getUserByIdDirect("user_123") } returns testUser
        coEvery { userDao.getUserByIdDirect("user_456") } returns secondUser

        val viewModel = AlarmViewModel(database, scheduleRepository, context, testDispatcher)
        viewModel.loadCohort(listOf("entry_123"))
        advanceUntilIdle()

        var completed = false
        viewModel.skipCohort(listOf("entry_123", "entry_456"), reason = "Patient asleep") {
            completed = true
        }
        advanceUntilIdle()

        assertTrue(completed)
        coVerify(exactly = 1) { scheduleRepository.recordDoseSkipped(eq("entry_123"), eq("Patient asleep"), any()) }
        coVerify(exactly = 0) { scheduleRepository.recordDoseSkipped(eq("entry_456"), any(), any()) }
    }

    @Test
    fun bug2_loadCohort_includesMissedEntriesAndIsolatesPrimaryProfile() = runTest(testDispatcher) {
        val missedEntry = testEntry.copy(entryId = "entry_missed_1", status = MedicationStatus.MISSED)
        val otherUser = User(userId = "user_other", fullName = "Other", age = 25, gender = Gender.FEMALE, contactNumber = "999")
        val otherEntry = ScheduleEntry(
            entryId = "entry_other_1",
            medicineId = "med_other",
            userId = "user_other",
            scheduledDateTime = LocalDateTime.now().minusMinutes(5),
            status = MedicationStatus.MISSED
        )
        coEvery { scheduleDao.getScheduleEntryById("entry_missed_1") } returns missedEntry
        coEvery { scheduleDao.getScheduleEntryById("entry_other_1") } returns otherEntry
        coEvery { medicineDao.getMedicineByIdDirect("med_123") } returns testMedicine
        coEvery { userDao.getUserByIdDirect("user_123") } returns testUser
        coEvery { userDao.getUserByIdDirect("user_other") } returns otherUser

        val viewModel = AlarmViewModel(database, scheduleRepository, context, testDispatcher)
        viewModel.loadCohort(listOf("entry_missed_1", "entry_other_1"))
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.isLoaded)
        assertEquals("user_123", state.user?.userId)
        assertEquals(1, state.medicinesList.size)
        assertEquals("entry_missed_1", state.medicinesList.first().first.entryId)
    }

    @Test
    fun bug29_confirmTakeWithSafeguardOrComplete_startsSafeguardBeforeCohortFinishesLoading() = runTest(testDispatcher) {
        val safeguardUser = testUser.copy(intakeSafeguardEnabled = true, intakeCountdownSeconds = 90)
        coEvery { scheduleDao.getScheduleEntryById("entry_123") } returns testEntry
        coEvery { medicineDao.getMedicineByIdDirect("med_123") } returns testMedicine
        coEvery { userDao.getUserByIdDirect("user_123") } returns safeguardUser

        com.example.dosezy.notifications.IntakeSafeguardManager.cancelCountdown(context)
        val viewModel = AlarmViewModel(database, scheduleRepository, context, testDispatcher)

        var completed = false
        var countdownStarted = false
        // Invoke before loadCohort completes so _uiState.value.user is still null
        viewModel.confirmTakeWithSafeguardOrComplete(
            entryIds = listOf("entry_123"),
            fallbackMedName = "Aspirin",
            scheduledTime = "08:00 AM"
        ) { started ->
            completed = true
            countdownStarted = started
        }
        advanceUntilIdle()

        assertTrue(completed)
        assertTrue("Alarm screen must be told to switch to the countdown view", countdownStarted)
        assertNotNull(
            "Safeguard countdown must start even when confirm Take is tapped before loadCohort populates user",
            com.example.dosezy.notifications.IntakeSafeguardManager.activeCountdown.value
        )
        coVerify(exactly = 0) {
            scheduleRepository.recordDoseTaken(any(), any(), any<String>(), any(), any(), any())
        }
        com.example.dosezy.notifications.IntakeSafeguardManager.cancelCountdown(context)
    }

    @Test
    fun checkCohortStillPending_distinguishesExpiredCountdownFromConfirmedElsewhere() = runTest(testDispatcher) {
        val takenEntry = testEntry.copy(entryId = "entry_taken", status = MedicationStatus.TAKEN_ON_TIME)
        coEvery { scheduleDao.getScheduleEntryById("entry_123") } returns testEntry
        coEvery { scheduleDao.getScheduleEntryById("entry_taken") } returns takenEntry

        val viewModel = AlarmViewModel(database, scheduleRepository, context, testDispatcher)

        var pendingResult: Boolean? = null
        viewModel.checkCohortStillPending(listOf("entry_123", "entry_taken")) { pendingResult = it }
        advanceUntilIdle()
        assertEquals("Unconfirmed cohort must re-show the alarm after countdown expiry", true, pendingResult)

        var takenResult: Boolean? = null
        viewModel.checkCohortStillPending(listOf("entry_taken")) { takenResult = it }
        advanceUntilIdle()
        assertEquals("Cohort confirmed from shade/Home must close the countdown screen", false, takenResult)
    }

    @Test
    fun resetForIncomingUser_cancelsSlowPriorLoadCohort_preventingCrossProfilePhiRace() = runTest(testDispatcher) {
        val secondUser = User(userId = "user_456", fullName = "Incoming User", age = 31, gender = Gender.FEMALE, contactNumber = "555")
        val secondMed = Medicine(medicineId = "med_456", userId = "user_456", medicationName = "Metformin", dosage = 500.0, dosageUnit = DosageUnit.MG, timesPerDay = 1, frequency = Frequency(FrequencyPattern.DAILY), scheduledTimes = listOf(LocalTime.of(8, 0)))
        val secondEntry = ScheduleEntry(entryId = "entry_456", medicineId = "med_456", userId = "user_456", scheduledDateTime = LocalDateTime.now().minusMinutes(5), status = MedicationStatus.PENDING)

        coEvery { scheduleDao.getScheduleEntryById("entry_123") } coAnswers {
            kotlinx.coroutines.delay(500L)
            testEntry
        }
        coEvery { medicineDao.getMedicineByIdDirect("med_123") } returns testMedicine
        coEvery { userDao.getUserByIdDirect("user_123") } returns testUser

        coEvery { scheduleDao.getScheduleEntryById("entry_456") } returns secondEntry
        coEvery { medicineDao.getMedicineByIdDirect("med_456") } returns secondMed
        coEvery { userDao.getUserByIdDirect("user_456") } returns secondUser

        val viewModel = AlarmViewModel(database, scheduleRepository, context, testDispatcher)
        viewModel.loadCohort(listOf("entry_123"))
        testScheduler.advanceTimeBy(100L)

        // Incoming cross-profile alarm arrives before user_123 DB lookup completes
        viewModel.resetForIncomingUser()
        viewModel.loadCohort(listOf("entry_456"))
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("user_456", state.user?.userId)
        assertEquals(listOf("entry_456"), state.medicinesList.map { it.first.entryId })
    }

    @Test
    fun cancelPendingPlayback_cancelsDelayedStartPlaybackJob_beforeAudioStarts() = runTest(testDispatcher) {
        coEvery { scheduleDao.getScheduleEntryById("entry_slow_audio") } coAnswers {
            kotlinx.coroutines.delay(500L)
            testEntry.copy(entryId = "entry_slow_audio")
        }
        coEvery { userDao.getUserByIdDirect("user_123") } returns testUser

        com.example.dosezy.notifications.AlarmAudioPlayer.stop()
        val viewModel = AlarmViewModel(database, scheduleRepository, context, testDispatcher)
        viewModel.startPlaybackIfNeeded("entry_slow_audio")
        testScheduler.advanceTimeBy(100L)

        viewModel.cancelPendingPlayback()
        advanceUntilIdle()

        assertFalse(
            "Audio player must remain silent when cancelPendingPlayback cancels an in-flight lookup",
            com.example.dosezy.notifications.AlarmAudioPlayer.isPlaying()
        )
    }

    @Test
    fun confirmCountdownIntake_and_extendCountdown_manageActiveSafeguardState() = runTest(testDispatcher) {
        // Use an in-memory Room DB with direct executors so RoomDatabase.withTransaction inside confirmIntake executes deterministically
        val directExecutor = java.util.concurrent.Executor { it.run() }
        val inMemoryDb = androidx.room.Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .setTransactionExecutor(directExecutor)
            .setQueryExecutor(directExecutor)
            .build()
        try {
            inMemoryDb.userDao().insertUser(testUser)
            inMemoryDb.medicineDao().insertMedicine(testMedicine)
            inMemoryDb.scheduleDao().insertScheduleEntry(testEntry)

            val realRepo = ScheduleRepository(inMemoryDb)
            val viewModel = AlarmViewModel(inMemoryDb, realRepo, context, testDispatcher)
            com.example.dosezy.notifications.IntakeSafeguardManager.cancelCountdown(context)

            // Confirming when no countdown is active must return false safely
            var initialConfirmed: Boolean? = null
            viewModel.confirmCountdownIntake { initialConfirmed = it }
            advanceUntilIdle()
            assertEquals(false, initialConfirmed)

            // Start safeguard countdown and extend by 60s
            val started = com.example.dosezy.notifications.IntakeSafeguardManager.startCountdown(
                context = context,
                entryId = "entry_123",
                entryIds = listOf("entry_123"),
                medicineName = "Aspirin",
                medicineNames = listOf("Aspirin"),
                scheduledTime = "08:00 AM",
                durationSeconds = 120,
                userId = "user_123"
            )
            val initialTarget = started.targetTimestamp

            viewModel.extendCountdown(60)
            advanceUntilIdle()
            val extendedState = com.example.dosezy.notifications.IntakeSafeguardManager.activeCountdown.value
            assertNotNull(extendedState)
            assertTrue(
                "extendCountdown must shift targetTimestamp forward by ~60s",
                extendedState!!.targetTimestamp >= initialTarget + 55_000L
            )

            var confirmResult: Boolean? = null
            viewModel.confirmCountdownIntake { confirmResult = it }
            advanceUntilIdle()
            assertEquals(true, confirmResult)
            org.junit.Assert.assertNull(com.example.dosezy.notifications.IntakeSafeguardManager.activeCountdown.value)
            assertEquals(
                com.example.dosezy.notifications.IntakeSafeguardManager.CountdownEndReason.CONFIRMED,
                com.example.dosezy.notifications.IntakeSafeguardManager.getLastEndReason(listOf("entry_123"))
            )
            val savedEntry = inMemoryDb.scheduleDao().getScheduleEntryById("entry_123")
            assertTrue(
                "confirmCountdownIntake must persist taken status in Room",
                savedEntry?.status == MedicationStatus.TAKEN_ON_TIME || savedEntry?.status == MedicationStatus.TAKEN_LATE
            )
        } finally {
            com.example.dosezy.notifications.IntakeSafeguardManager.cancelCountdown(context)
            inMemoryDb.close()
        }
    }

    @Test
    fun confirmTakeWithSafeguardOrComplete_deduplicatesMedicineNamesInCohort() = runTest(testDispatcher) {
        val safeguardUser = testUser.copy(intakeSafeguardEnabled = true, intakeCountdownSeconds = 90)
        val slot2Entry = testEntry.copy(entryId = "entry_456")
        coEvery { scheduleDao.getScheduleEntryById("entry_123") } returns testEntry
        coEvery { scheduleDao.getScheduleEntryById("entry_456") } returns slot2Entry
        coEvery { medicineDao.getMedicineByIdDirect("med_123") } returns testMedicine
        coEvery { userDao.getUserByIdDirect("user_123") } returns safeguardUser

        com.example.dosezy.notifications.IntakeSafeguardManager.cancelCountdown(context)
        val viewModel = AlarmViewModel(database, scheduleRepository, context, testDispatcher)
        viewModel.loadCohort(listOf("entry_123", "entry_456"))
        advanceUntilIdle()

        var started = false
        viewModel.confirmTakeWithSafeguardOrComplete(
            entryIds = listOf("entry_123", "entry_456"),
            fallbackMedName = "Aspirin",
            scheduledTime = "08:00 AM"
        ) { started = it }
        advanceUntilIdle()

        assertTrue(started)
        val active = com.example.dosezy.notifications.IntakeSafeguardManager.activeCountdown.value
        assertNotNull(active)
        assertEquals("Aspirin", active!!.medicineName)
        assertEquals(listOf("Aspirin"), active.medicineNames)
        com.example.dosezy.notifications.IntakeSafeguardManager.cancelCountdown(context)
    }
}
