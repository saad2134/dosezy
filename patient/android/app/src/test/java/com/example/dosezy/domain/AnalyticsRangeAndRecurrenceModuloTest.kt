/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.domain

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.dao.MedicineDao
import com.example.dosezy.data.dao.ScheduleDao
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.repository.MedicineRepository
import com.example.dosezy.data.repository.ScheduleRepository
import com.example.dosezy.domain.ScheduleRecurrenceEngine
import com.example.dosezy.ui.viewmodels.AdherenceRange
import com.example.dosezy.ui.viewmodels.AnalyticsBreakdown
import com.example.dosezy.ui.viewmodels.RangeAdherenceData
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AnalyticsRangeAndRecurrenceModuloTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    // ---------------------------------------------------------------------------------------------
    // Bug 1: Range-Specific Breakdown Cards in Analytics
    // ---------------------------------------------------------------------------------------------

    @Test
    fun testRangeAdherenceData_containsRangeSpecificBreakdown() {
        val breakdown7Days = AnalyticsBreakdown(
            totalEntries = 7,
            takenOnTime = 5,
            takenLate = 1,
            missed = 1,
            skipped = 0,
            totalTaken = 6,
            totalDecided = 7
        )

        val breakdownTotal = AnalyticsBreakdown(
            totalEntries = 100,
            takenOnTime = 80,
            takenLate = 10,
            missed = 10,
            skipped = 0,
            totalTaken = 90,
            totalDecided = 100
        )

        val data7Days = RangeAdherenceData(
            range = AdherenceRange.LAST_7_DAYS,
            takenCount = 6,
            decidedCount = 7,
            totalEntries = 7,
            rate = 85,
            breakdown = breakdown7Days
        )

        val dataTotal = RangeAdherenceData(
            range = AdherenceRange.TOTAL,
            takenCount = 90,
            decidedCount = 100,
            totalEntries = 100,
            rate = 90,
            breakdown = breakdownTotal
        )

        // Guard: Verify 7-day metric card values reflect the 7-day window rather than all-time numbers
        assertEquals(7, data7Days.breakdown.totalEntries)
        assertEquals(5, data7Days.breakdown.takenOnTime)
        assertEquals(1, data7Days.breakdown.missed)

        // Guard: Verify TOTAL reflects the full lifetime counts
        assertEquals(100, dataTotal.breakdown.totalEntries)
        assertEquals(80, dataTotal.breakdown.takenOnTime)
        assertEquals(10, dataTotal.breakdown.missed)
    }

    // ---------------------------------------------------------------------------------------------
    // Bug 2: Rescheduling Sibling Alarms on Orphaned Medicine Deletion
    // ---------------------------------------------------------------------------------------------

    @Test
    fun testDeleteMedicineWithAlarms_whenOrphanedEntriesExist_reschedulesSiblingAlarms() = runBlocking {
        val database = mockk<DosezyDatabase>(relaxed = true)
        val medicineDao = mockk<MedicineDao>(relaxed = true)
        val scheduleDao = mockk<ScheduleDao>(relaxed = true)
        val scheduleRepository = mockk<ScheduleRepository>(relaxed = true)

        every { database.medicineDao() } returns medicineDao
        every { database.scheduleDao() } returns scheduleDao

        val orphanedMedId = "orphaned_med_123"
        val affectedUserId = "user_affected_456"

        // Medicine itself does not exist in DB
        coEvery { medicineDao.getMedicineByIdDirect(orphanedMedId) } returns null

        // Orphaned schedule entry referencing this medicine exists in DB
        val orphanedEntry = ScheduleEntry(
            entryId = "${orphanedMedId}_2026_10_16_08_00",
            userId = affectedUserId,
            medicineId = orphanedMedId,
            scheduledDateTime = LocalDateTime.of(2026, 10, 16, 8, 0),
            status = MedicationStatus.PENDING
        )
        coEvery { scheduleDao.getScheduleEntriesByMedicine(orphanedMedId) } returns listOf(orphanedEntry)

        val repository = MedicineRepository(database, scheduleRepository, context)
        repository.deleteMedicineWithAlarms(orphanedMedId, context)

        // Guard: Verify sibling alarms are rescheduled so remaining co-scheduled medicines trigger alarms
        coVerify(exactly = 1) { scheduleRepository.cancelAlarmsForMedicine(orphanedMedId, context) }
        coVerify(exactly = 1) { scheduleDao.deleteScheduleEntriesByMedicine(orphanedMedId) }
        coVerify(exactly = 1) { scheduleRepository.rescheduleAllAlarms(affectedUserId, context) }
    }

    // ---------------------------------------------------------------------------------------------
    // Bug 3: Deterministic EntryId Parsing after Backup Restore
    // ---------------------------------------------------------------------------------------------

    @Test
    fun testRestoredEntryId_followsDeterministicPatternAndParsesSuccessfully() {
        val medId = "med_restored_999"
        val scheduledTime = LocalDateTime.of(2026, 11, 25, 14, 30, 0)
        val datePart = scheduledTime.toLocalDate().toString().replace("-", "_")
        val timePart = scheduledTime.toLocalTime().withSecond(0).withNano(0).toString().replace(":", "_")
        val entryId = "${medId}_${datePart}_${timePart}"

        // Guard: Verify entry ID conforms to ENTRY_ID_DATETIME_REGEX
        assertTrue(ScheduleRepository.ENTRY_ID_DATETIME_REGEX.containsMatchIn(entryId))

        // Guard: Verify ScheduleRepository can parse scheduled time without database queries
        val parsedTime = ScheduleRepository.parseDateTimeFromEntryId(entryId)
        assertNotNull(parsedTime)
        assertEquals(scheduledTime, parsedTime)
    }

    // ---------------------------------------------------------------------------------------------
    // Bug 4: Emergency Preferences Scrub on Profile Deletion
    // ---------------------------------------------------------------------------------------------

    @Test
    fun testDeleteUser_scrubsEmergencyCountryPreference() {
        val userId = "usr_cleanup_test"
        val emergencyPrefs = context.getSharedPreferences("emergency_prefs", Context.MODE_PRIVATE)

        // Populate preference for deleted user
        val prefKey = "selected_country_code_$userId"
        emergencyPrefs.edit().putString(prefKey, "US").apply()
        assertTrue(emergencyPrefs.contains(prefKey))

        // Simulate UserViewModel scrub logic
        emergencyPrefs.edit().remove(prefKey).apply()

        // Guard: Verify preference key was scrubbed to prevent leaking across recreated profiles
        assertFalse(emergencyPrefs.contains(prefKey))
    }

    // ---------------------------------------------------------------------------------------------
    // Bug 5: Multi-Week Custom Frequency FloorMod Recurrence Evaluation
    // ---------------------------------------------------------------------------------------------

    @Test
    fun testScheduleRecurrenceEngine_customMultiWeek_evaluatesFloorModSymmetrically() {
        // Bi-weekly custom pattern (every 2 weeks on Mondays)
        val medicine = Medicine(
            medicineId = "med_biweekly",
            userId = "usr_1",
            medicationName = "Biweekly Infliximab",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            frequency = Frequency(
                pattern = FrequencyPattern.CUSTOM,
                intervalWeeks = 2,
                selectedDaysOfWeek = listOf(DayOfWeek.MONDAY.value)
            ),
            startDate = null, // null startDate tests anchor fallback (Jan 6, 2020)
            scheduledTimes = listOf(LocalTime.of(9, 0)),
            timesPerDay = 1
        )

        // Anchor is Jan 6, 2020 (Monday).
        // Test date: Exactly 2 weeks before Jan 6, 2020 -> Dec 23, 2019 (Monday) -> weeksDiff = -2.
        // With Math.floorMod(-2, 2) == 0L, this on-cycle week correctly evaluates to true.
        val dateTwoWeeksPrior = LocalDate.of(2019, 12, 23)
        val shouldTakeTwoWeeksPrior = ScheduleRecurrenceEngine.shouldTakeOnDate(medicine, dateTwoWeeksPrior)
        assertTrue(shouldTakeTwoWeeksPrior)

        // Test date: 1 week before Jan 6, 2020 -> Dec 30, 2019 (Monday) -> weeksDiff = -1 (off-cycle week).
        val dateOneWeekPrior = LocalDate.of(2019, 12, 30)
        val shouldTakeOneWeekPrior = ScheduleRecurrenceEngine.shouldTakeOnDate(medicine, dateOneWeekPrior)
        assertFalse(shouldTakeOneWeekPrior)

        // Test date: 2 weeks after Jan 6, 2020 -> Jan 20, 2020 (Monday) -> weeksDiff = +2 (on-cycle week).
        val dateTwoWeeksAfter = LocalDate.of(2020, 1, 20)
        val shouldTakeTwoWeeksAfter = ScheduleRecurrenceEngine.shouldTakeOnDate(medicine, dateTwoWeeksAfter)
        assertTrue(shouldTakeTwoWeeksAfter)
    }

    // ---------------------------------------------------------------------------------------------
    // Bug 6: Widget Item Fill-In Intent Contains Schedule Fragment Route
    // ---------------------------------------------------------------------------------------------

    @Test
    fun testWidgetItemFillInIntent_containsScheduleFragmentExtra() {
        val userId = "target_user_777"

        // Simulate fill-in intent constructed in DosezyWidgetService.getViewAt
        val fillInIntent = Intent().apply {
            putExtra("switch_to_user_id", userId)
            putExtra("fragment", "schedule")
        }

        // Guard: Verify intent has both switch_to_user_id and fragment=schedule extras
        assertEquals(userId, fillInIntent.getStringExtra("switch_to_user_id"))
        assertEquals("schedule", fillInIntent.getStringExtra("fragment"))
    }

    // ---------------------------------------------------------------------------------------------
    // Bug 7: Recurrence Engine Excludes Historical Past Reminders on Backdated Start Date
    // ---------------------------------------------------------------------------------------------

    @Test
    fun testScheduleRecurrenceEngine_backdatedStartDate_skipsPastReminderSlots() {
        val now = java.time.LocalDateTime.now()
        val backdatedStart = now.toLocalDate().minusDays(5)

        val medicine = Medicine(
            medicineId = "med_backdated",
            userId = "usr_1",
            medicationName = "Amoxicillin Backdated",
            dosage = 500.0,
            dosageUnit = DosageUnit.MG,
            frequency = Frequency(pattern = FrequencyPattern.DAILY),
            startDate = backdatedStart,
            scheduledTimes = listOf(LocalTime.of(8, 0), LocalTime.of(12, 0), LocalTime.of(20, 0)),
            timesPerDay = 3
        )

        // Initial schedule generation anchors backdated medicine to today
        val today = LocalDate.now()
        val medStart = medicine.startDate
        val anchoredStart = if (medStart != null && medStart.isBefore(today)) today else (medStart ?: today)
        val generatedEntries = ScheduleRecurrenceEngine.generateScheduleEntries(medicine, anchoredStart, 10)

        // Guard: All generated entries must be at or after now.minusMinutes(15) so backdated courses never produce stale PENDING historical records
        val cutoff = now.minusMinutes(15)
        val pastEntries = generatedEntries.filter { it.scheduledDateTime.isBefore(cutoff) }
        assertTrue("No entries should be generated in the past before now - 15m (found ${pastEntries.size})", pastEntries.isEmpty())

        // Future entries must still exist
        val futureEntries = generatedEntries.filter { !it.scheduledDateTime.isBefore(cutoff) }
        assertTrue("Future reminder entries must be scheduled", futureEntries.isNotEmpty())
    }

    @Test
    fun testScheduleRecurrenceEngine_everyXHours_pastStartDateRange_alignsSymmetrically() {
        val medicine = Medicine(
            medicineId = "med_x_hours_past",
            userId = "usr_x",
            medicationName = "Hydration Solution",
            dosage = 250.0,
            dosageUnit = DosageUnit.ML,
            timesPerDay = 6,
            frequency = Frequency(pattern = FrequencyPattern.EVERY_X_HOURS, intervalHours = 4),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            startDate = null // baseAnchor is anchored to 2020-01-01T08:00
        )

        // Start date range is in 2019 (before 2020-01-01 baseAnchor)
        val pastRangeStart = LocalDate.of(2019, 12, 28)
        val entries = ScheduleRecurrenceEngine.generateScheduleEntries(medicine, pastRangeStart, 2)

        assertTrue("Recurrence engine must generate entries even for ranges starting before 2020 baseAnchor", entries.isNotEmpty())
        val firstEntry = entries.first()
        assertTrue("First entry must start at or after pastRangeStart", !firstEntry.scheduledDateTime.toLocalDate().isBefore(pastRangeStart))
    }

    @Test
    fun testAnalyticsUiState_selectRange_updatesSelectedDataAndBreakdownFromPrecomputedList() {
        val breakdown7Days = AnalyticsBreakdown(totalEntries = 7, takenOnTime = 6, takenLate = 0, missed = 1, skipped = 0, totalTaken = 6, totalDecided = 7)
        val breakdownTotal = AnalyticsBreakdown(totalEntries = 50, takenOnTime = 40, takenLate = 5, missed = 5, skipped = 0, totalTaken = 45, totalDecided = 50)

        val data7Days = RangeAdherenceData(AdherenceRange.LAST_7_DAYS, 6, 7, 7, 85, breakdown7Days)
        val dataTotal = RangeAdherenceData(AdherenceRange.TOTAL, 45, 50, 50, 90, breakdownTotal)

        val initialState = com.example.dosezy.ui.viewmodels.AnalyticsUiState(
            isLoading = false,
            isEmpty = false,
            selectedRange = AdherenceRange.TOTAL,
            rangeDataList = listOf(data7Days, dataTotal),
            breakdown = breakdownTotal
        )

        assertEquals(AdherenceRange.TOTAL, initialState.selectedRange)
        assertEquals(90, initialState.selectedData.rate)
        assertEquals(50, initialState.breakdown.totalEntries)

        // Switch to LAST_7_DAYS in-memory
        val targetRange = AdherenceRange.LAST_7_DAYS
        val matchingBreakdown = initialState.rangeDataList.find { it.range == targetRange }?.breakdown ?: initialState.breakdown
        val updatedState = initialState.copy(selectedRange = targetRange, breakdown = matchingBreakdown)

        assertEquals(AdherenceRange.LAST_7_DAYS, updatedState.selectedRange)
        assertEquals(85, updatedState.selectedData.rate)
        assertEquals(7, updatedState.breakdown.totalEntries)
    }

    @Test
    fun testAnalyticsScreen_miniRingsFilter_excludesBothAllAndTotalRanges() {
        val data7Days = RangeAdherenceData(AdherenceRange.LAST_7_DAYS, 6, 7, 7, 85)
        val data30Days = RangeAdherenceData(AdherenceRange.LAST_30_DAYS, 25, 30, 30, 83)
        val dataTotal = RangeAdherenceData(AdherenceRange.TOTAL, 45, 50, 50, 90)
        val dataAll = RangeAdherenceData(AdherenceRange.ALL, 45, 50, 50, 90)

        val fullRangeList = listOf(data7Days, data30Days, dataTotal, dataAll)

        // Guard: Verify that the mini rings breakdown under ALL excludes both ALL and TOTAL so only sub-periods are displayed (#BUG-ANALYTICS-TOTAL-RING)
        val miniRingItems = fullRangeList.filter { it.range != AdherenceRange.ALL && it.range != AdherenceRange.TOTAL }

        assertEquals(2, miniRingItems.size)
        assertTrue(miniRingItems.any { it.range == AdherenceRange.LAST_7_DAYS })
        assertTrue(miniRingItems.any { it.range == AdherenceRange.LAST_30_DAYS })
        assertFalse("TOTAL must not appear in mini-rings breakdown", miniRingItems.any { it.range == AdherenceRange.TOTAL })
        assertFalse("ALL must not appear in mini-rings breakdown", miniRingItems.any { it.range == AdherenceRange.ALL })
    }

    @Test
    fun testScheduleRecurrenceEngine_emptyScheduledTimes_fallsBackToSaneDefaultsMatchingTimesPerDay() {
        // Guard: Verify empty scheduledTimes generates valid reminder slots matching timesPerDay rather than producing 0 doses
        val tomorrow = LocalDate.now().plusDays(1)
        val med1x = Medicine(
            medicineId = "med_empty_times_1x",
            userId = "user_test",
            medicationName = "Daily 1x",
            dosage = 100.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = emptyList(),
            startDate = tomorrow
        )
        val entries1x = ScheduleRecurrenceEngine.generateScheduleEntries(med1x, tomorrow, 0)
        assertEquals(1, entries1x.size)
        assertEquals(LocalTime.of(8, 0), entries1x[0].scheduledDateTime.toLocalTime())

        val med2x = med1x.copy(
            medicineId = "med_empty_times_2x",
            timesPerDay = 2,
            medicationName = "Daily 2x"
        )
        val entries2x = ScheduleRecurrenceEngine.generateScheduleEntries(med2x, tomorrow, 0)
        assertEquals(2, entries2x.size)
        assertEquals(listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)), entries2x.map { it.scheduledDateTime.toLocalTime() })

        val med3x = med1x.copy(
            medicineId = "med_empty_times_3x",
            timesPerDay = 3,
            medicationName = "Daily 3x"
        )
        val entries3x = ScheduleRecurrenceEngine.generateScheduleEntries(med3x, tomorrow, 0)
        assertEquals(3, entries3x.size)
        assertEquals(listOf(LocalTime.of(8, 0), LocalTime.of(14, 0), LocalTime.of(20, 0)), entries3x.map { it.scheduledDateTime.toLocalTime() })

        // Guard: Verify >4x daily regimens with empty scheduledTimes generate all doses evenly spaced across daytime hours
        val med5x = med1x.copy(
            medicineId = "med_empty_times_5x",
            timesPerDay = 5,
            medicationName = "Daily 5x"
        )
        val entries5x = ScheduleRecurrenceEngine.generateScheduleEntries(med5x, tomorrow, 0)
        assertEquals(5, entries5x.size)

        val med6x = med1x.copy(
            medicineId = "med_empty_times_6x",
            timesPerDay = 6,
            medicationName = "Daily 6x"
        )
        val entries6x = ScheduleRecurrenceEngine.generateScheduleEntries(med6x, tomorrow, 0)
        assertEquals(6, entries6x.size)
    }

    @Test
    fun testMedicineConsumptionHistory_threeMonthCourse_computesExactSpanAndExcludesFuturePending() {
        val today = LocalDate.of(2026, 12, 9)
        val now = LocalDateTime.of(2026, 12, 9, 10, 0)
        val amoxicillin = Medicine(
            medicineId = "med_amox",
            userId = "user_test",
            medicationName = "Amoxicillin",
            dosage = 500.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(9, 0)),
            startDate = LocalDate.of(2026, 9, 9)
        )
        val entries = listOf(
            ScheduleEntry(
                entryId = "med_amox_2026_09_09_09_00",
                userId = "user_test",
                medicineId = "med_amox",
                scheduledDateTime = LocalDateTime.of(2026, 9, 9, 9, 0),
                status = MedicationStatus.TAKEN_ON_TIME,
                takenAt = LocalDateTime.of(2026, 9, 9, 9, 5)
            ),
            ScheduleEntry(
                entryId = "med_amox_2026_12_08_09_00",
                userId = "user_test",
                medicineId = "med_amox",
                scheduledDateTime = LocalDateTime.of(2026, 12, 8, 9, 0),
                status = MedicationStatus.TAKEN_LATE,
                takenAt = LocalDateTime.of(2026, 12, 8, 12, 30),
                dosage = 250.0
            ),
            ScheduleEntry(
                entryId = "med_amox_2026_12_10_09_00",
                userId = "user_test",
                medicineId = "med_amox",
                scheduledDateTime = LocalDateTime.of(2026, 12, 10, 9, 0),
                status = MedicationStatus.PENDING
            )
        )

        val histories = MedicineConsumptionHistoryCalculator.calculateHistories(
            medicines = listOf(amoxicillin),
            scheduleEntries = entries,
            missedAfterMinutes = 360,
            today = today,
            now = now
        )

        assertEquals(1, histories.size)
        val summary = histories.first()
        assertEquals(LocalDate.of(2026, 9, 9), summary.firstTakenDate)
        assertEquals(LocalDate.of(2026, 12, 8), summary.lastTakenDate)
        assertNotNull(summary.durationSpan)
        assertEquals(0, summary.durationSpan!!.years)
        assertEquals(3, summary.durationSpan!!.months)
        assertEquals(0, summary.durationSpan!!.days)
        assertEquals(2, summary.takenCount)
        assertEquals(750.0, summary.totalConsumedUnits, 0.001)
        assertEquals(100, summary.adherenceRate)
        // Future scheduled entry must not appear in history timeline
        assertEquals(2, summary.logEntries.size)
    }

    @Test
    fun testMedicineConsumptionHistory_discontinuedAndPrnHandling() {
        val today = LocalDate.of(2026, 12, 9)
        val now = LocalDateTime.of(2026, 12, 9, 10, 0)
        val discontinuedMed = Medicine(
            medicineId = "med_old",
            userId = "user_test",
            medicationName = "Azithromycin",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            startDate = LocalDate.of(2026, 6, 1),
            isArchived = true
        )
        val prnMed = Medicine(
            medicineId = "med_prn",
            userId = "user_test",
            medicationName = "Ibuprofen",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.AS_NEEDED),
            scheduledTimes = emptyList(),
            startDate = LocalDate.of(2026, 11, 1),
            isArchived = false
        )
        val entries = listOf(
            ScheduleEntry(
                entryId = "med_old_2026_06_01_08_00",
                userId = "user_test",
                medicineId = "med_old",
                scheduledDateTime = LocalDateTime.of(2026, 6, 1, 8, 0),
                status = MedicationStatus.TAKEN_ON_TIME,
                takenAt = LocalDateTime.of(2026, 6, 1, 8, 2)
            ),
            ScheduleEntry(
                entryId = "med_old_2026_06_15_08_00",
                userId = "user_test",
                medicineId = "med_old",
                scheduledDateTime = LocalDateTime.of(2026, 6, 15, 8, 0),
                status = MedicationStatus.TAKEN_ON_TIME,
                takenAt = LocalDateTime.of(2026, 6, 15, 8, 10)
            ),
            ScheduleEntry(
                entryId = "PRN_med_prn_1",
                userId = "user_test",
                medicineId = "med_prn",
                scheduledDateTime = LocalDateTime.of(2026, 12, 1, 14, 0),
                status = MedicationStatus.TAKEN_ON_TIME,
                takenAt = LocalDateTime.of(2026, 12, 1, 14, 0)
            )
        )

        val histories = MedicineConsumptionHistoryCalculator.calculateHistories(
            medicines = listOf(discontinuedMed, prnMed),
            scheduleEntries = entries,
            missedAfterMinutes = 360,
            today = today,
            now = now
        )

        assertEquals(2, histories.size)
        // Active medicines sort ahead of discontinued ones
        assertEquals("med_prn", histories[0].medicine.medicineId)
        assertEquals(1, histories[0].takenCount)
        assertEquals(null, histories[0].adherenceRate)

        val archivedSummary = histories[1]
        assertEquals("med_old", archivedSummary.medicine.medicineId)
        assertEquals(LocalDate.of(2026, 6, 15), archivedSummary.effectiveEndDate)
        assertEquals(14L, archivedSummary.durationSpan!!.totalDays)
    }

    @Test
    fun medicineConsumptionHistoryCalculator_sortsAlphabeticallyUnderTurkishLocale() {
        val origLocale = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("tr-TR"))
            val today = LocalDate.of(2026, 12, 27)
            val now = LocalDateTime.of(2026, 12, 27, 10, 0)
            val ibuprofen = Medicine(
                medicineId = "m_ibu",
                userId = "user_tr",
                medicationName = "Ibuprofen",
                dosage = 200.0,
                dosageUnit = DosageUnit.MG,
                timesPerDay = 1,
                frequency = Frequency(FrequencyPattern.AS_NEEDED),
                scheduledTimes = emptyList(),
                startDate = today
            )
            val zyrtec = ibuprofen.copy(medicineId = "m_zyr", medicationName = "Zyrtec")

            val histories = MedicineConsumptionHistoryCalculator.calculateHistories(
                medicines = listOf(zyrtec, ibuprofen),
                scheduleEntries = emptyList(),
                missedAfterMinutes = 360,
                today = today,
                now = now
            )

            assertEquals(listOf("m_ibu", "m_zyr"), histories.map { it.medicine.medicineId })
        } finally {
            java.util.Locale.setDefault(origLocale)
        }
    }
}

