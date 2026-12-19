package com.example.dosezy

import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.MedicationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/**
 * Tests for [Medicine.generateScheduleEntries] and the underlying
 * `shouldTakeOnDate` frequency logic across all patterns.
 */
class ScheduleGenerationTest {

    // ───────────────────────────────────────────────────────────────
    // Helpers
    // ───────────────────────────────────────────────────────────────

    private fun med(
        freq: Frequency,
        times: List<LocalTime> = listOf(LocalTime.of(8, 0)),
        start: LocalDate? = null,
        end: LocalDate? = null,
        archived: Boolean = false,
        customDosages: Map<String, Double>? = null,
        dosage: Double = 100.0
    ) = Medicine(
        medicineId = "med_1",
        userId = "usr_1",
        medicationName = "TestMed",
        dosage = dosage,
        dosageUnit = DosageUnit.MG,
        timesPerDay = times.size,
        frequency = freq,
        scheduledTimes = times,
        startDate = start,
        endDate = end,
        isArchived = archived,
        customDosages = customDosages
    )

    // ───────────────────────────────────────────────────────────────
    // 1. DAILY frequency
    // ───────────────────────────────────────────────────────────────

    @Test
    fun dailyMedicine_generatesOneEntryPerSlotPerDay() {
        val start = LocalDate.of(2027, 12, 1)
        val m = med(Frequency(FrequencyPattern.DAILY), times = listOf(LocalTime.of(9, 0), LocalTime.of(21, 0)))
        val entries = m.generateScheduleEntries(startDateRange = start, days = 2) // 3 days inclusive (start, +1, +2)
        // 3 days × 2 slots = 6
        assertEquals(6, entries.size)
    }

    @Test
    fun dailyMedicine_entryIdsAreDeterministic() {
        val start = LocalDate.of(2027, 12, 1)
        val m = med(Frequency(FrequencyPattern.DAILY))
        val run1 = m.generateScheduleEntries(startDateRange = start, days = 0)
        val run2 = m.generateScheduleEntries(startDateRange = start, days = 0)
        assertEquals(run1.map { it.entryId }, run2.map { it.entryId })
    }

    @Test
    fun dailyMedicine_entryIdsUniqueAcrossSlots() {
        val start = LocalDate.of(2027, 12, 1)
        val m = med(
            Frequency(FrequencyPattern.DAILY),
            times = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0))
        )
        val entries = m.generateScheduleEntries(startDateRange = start, days = 2)
        val ids = entries.map { it.entryId }
        assertEquals(ids.size, ids.toSet().size) // all unique
    }

    // ───────────────────────────────────────────────────────────────
    // 2. WEEKLY frequency with explicit selected days
    // ───────────────────────────────────────────────────────────────

    @Test
    fun weeklyMedicine_onlyOnSelectedDaysOfWeek() {
        // Mon=1, Wed=3, Fri=5
        val start = LocalDate.of(2027, 12, 7) // Monday
        val m = med(
            Frequency(FrequencyPattern.WEEKLY, selectedDaysOfWeek = listOf(1, 3, 5))
        )
        val entries = m.generateScheduleEntries(startDateRange = start, days = 6) // Mon-Sun
        val days = entries.map { it.scheduledDateTime.dayOfWeek }
        assertTrue(days.all { it in listOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY) })
        assertEquals(3, entries.size) // 1 slot × 3 matching days
    }

    @Test
    fun weeklyMedicine_fallbackDaysPerWeek() {
        // No selectedDaysOfWeek, daysPerWeek = 3 means Mon,Tue,Wed (value ≤ 3)
        val start = LocalDate.of(2027, 12, 7) // Monday
        val m = med(
            Frequency(FrequencyPattern.WEEKLY, daysPerWeek = 3)
        )
        val entries = m.generateScheduleEntries(startDateRange = start, days = 6) // Mon-Sun
        val days = entries.map { it.scheduledDateTime.dayOfWeek }
        assertTrue(days.all { it.value <= 3 })
        assertEquals(3, entries.size)
    }

    // ───────────────────────────────────────────────────────────────
    // 3. MONTHLY frequency
    // ───────────────────────────────────────────────────────────────

    @Test
    fun monthlyMedicine_selectedDaysOfMonth() {
        // Take on 1st, 15th, 28th of the month
        val start = LocalDate.of(2027, 12, 1)
        val m = med(
            Frequency(FrequencyPattern.MONTHLY, selectedDaysOfMonth = listOf(1, 15, 28))
        )
        val entries = m.generateScheduleEntries(startDateRange = start, days = 30)
        val daysOfMonth = entries.map { it.scheduledDateTime.dayOfMonth }
        assertTrue(daysOfMonth.all { it in listOf(1, 15, 28) })
    }

    @Test
    fun monthlyMedicine_day31CoercedInShortMonth() {
        // Selected day 31 in February → should coerce to 28 (or 29 in leap year)
        val start = LocalDate.of(2026, 2, 1) // February 2026 has 28 days
        val m = med(
            Frequency(FrequencyPattern.MONTHLY, selectedDaysOfMonth = listOf(31))
        )
        val entries = m.generateScheduleEntries(startDateRange = start, days = 27) // Entire Feb
        // Day 31 coerced to 28 → should match Feb 28
        val daysOfMonth = entries.map { it.scheduledDateTime.dayOfMonth }
        assertTrue(28 in daysOfMonth)
    }

    // ───────────────────────────────────────────────────────────────
    // 4. EVERY_X_DAYS frequency
    // ───────────────────────────────────────────────────────────────

    @Test
    fun everyXDays_respectsIntervalFromStartDate() {
        val start = LocalDate.of(2027, 12, 1)
        val m = med(
            Frequency(FrequencyPattern.EVERY_X_DAYS, intervalDays = 3),
            start = start
        )
        // Generate 10 days: Dec 1..Dec 10
        val entries = m.generateScheduleEntries(startDateRange = start, days = 9)
        val dates = entries.map { it.scheduledDateTime.toLocalDate() }
        // Day 0 (Dec 1), Day 3 (Dec 4), Day 6 (Dec 7), Day 9 (Dec 10): 4 entries
        assertEquals(4, entries.size)
        assertTrue(start in dates)
        assertTrue(start.plusDays(3) in dates)
        assertTrue(start.plusDays(6) in dates)
        assertTrue(start.plusDays(9) in dates)
    }

    @Test
    fun everyXDays_intervalDefaultsTo2WhenNull() {
        val start = LocalDate.of(2027, 12, 1)
        val m = med(
            Frequency(FrequencyPattern.EVERY_X_DAYS, intervalDays = null),
            start = start
        )
        val entries = m.generateScheduleEntries(startDateRange = start, days = 5) // 6 days
        // Default interval 2: Day 0, Day 2, Day 4 → 3 entries
        assertEquals(3, entries.size)
    }

    // ───────────────────────────────────────────────────────────────
    // 5. AS_NEEDED (PRN): should never generate entries
    // ───────────────────────────────────────────────────────────────

    @Test
    fun asNeededMedicine_generatesZeroEntries() {
        val start = LocalDate.of(2027, 12, 1)
        val m = med(Frequency(FrequencyPattern.AS_NEEDED))
        val entries = m.generateScheduleEntries(startDateRange = start, days = 30)
        assertTrue(entries.isEmpty())
    }

    // ───────────────────────────────────────────────────────────────
    // 6. Archived medicine guard
    // ───────────────────────────────────────────────────────────────

    @Test
    fun archivedMedicine_generatesZeroEntries() {
        val start = LocalDate.of(2027, 12, 1)
        val m = med(Frequency(FrequencyPattern.DAILY), archived = true)
        val entries = m.generateScheduleEntries(startDateRange = start, days = 30)
        assertTrue(entries.isEmpty())
    }

    // ───────────────────────────────────────────────────────────────
    // 7. Course date bounds
    // ───────────────────────────────────────────────────────────────

    @Test
    fun medicine_respectsStartAndEndDateBounds() {
        val rangeStart = LocalDate.of(2027, 12, 1)
        val medStart = LocalDate.of(2027, 12, 5)
        val medEnd = LocalDate.of(2027, 12, 10)
        val m = med(Frequency(FrequencyPattern.DAILY), start = medStart, end = medEnd)
        val entries = m.generateScheduleEntries(startDateRange = rangeStart, days = 30)
        val dates = entries.map { it.scheduledDateTime.toLocalDate() }
        // No entries before medStart or after medEnd
        assertTrue(dates.all { !it.isBefore(medStart) && !it.isAfter(medEnd) })
        // Should have 6 entries: Dec 5,6,7,8,9,10
        assertEquals(6, entries.size)
    }

    @Test
    fun medicine_emptyWhenStartAfterEnd() {
        val rangeStart = LocalDate.of(2027, 12, 15)
        val medStart = LocalDate.of(2027, 12, 20)
        val medEnd = LocalDate.of(2027, 12, 10) // end before start: invalid course
        val m = med(Frequency(FrequencyPattern.DAILY), start = medStart, end = medEnd)
        val entries = m.generateScheduleEntries(startDateRange = rangeStart, days = 30)
        assertTrue(entries.isEmpty())
    }

    // ───────────────────────────────────────────────────────────────
    // 8. Custom dosages in generated entries
    // ───────────────────────────────────────────────────────────────

    @Test
    fun generatedEntries_carryCorrectCustomDosage() {
        val start = LocalDate.of(2027, 12, 1)
        val custom = mapOf("08:00" to 25.0, "20:00" to 50.0)
        val m = med(
            Frequency(FrequencyPattern.DAILY),
            times = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)),
            customDosages = custom,
            dosage = 10.0
        )
        val entries = m.generateScheduleEntries(startDateRange = start, days = 0) // 1 day
        val morning = entries.first { it.scheduledDateTime.toLocalTime() == LocalTime.of(8, 0) }
        val evening = entries.first { it.scheduledDateTime.toLocalTime() == LocalTime.of(20, 0) }
        assertEquals(25.0, morning.dosage ?: 0.0, 0.001)
        assertEquals(50.0, evening.dosage ?: 0.0, 0.001)
    }

    // ───────────────────────────────────────────────────────────────
    // 9. Empty scheduled times
    // ───────────────────────────────────────────────────────────────

    @Test
    fun medicine_withNoScheduledTimes_generatesZeroEntries() {
        val start = LocalDate.of(2027, 12, 1)
        val m = med(Frequency(FrequencyPattern.DAILY), times = emptyList())
        val entries = m.generateScheduleEntries(startDateRange = start, days = 5)
        assertTrue(entries.isEmpty())
    }

    // ───────────────────────────────────────────────────────────────
    // 10. All generated entries default to PENDING
    // ───────────────────────────────────────────────────────────────

    @Test
    fun allGeneratedEntries_havePendingStatus() {
        val start = LocalDate.of(2027, 12, 1)
        val m = med(Frequency(FrequencyPattern.DAILY))
        val entries = m.generateScheduleEntries(startDateRange = start, days = 3)
        assertTrue(entries.all { it.status == MedicationStatus.PENDING })
    }

    @Test
    fun allGeneratedEntries_haveCorrectUserAndMedicineIds() {
        val start = LocalDate.of(2027, 12, 1)
        val m = med(Frequency(FrequencyPattern.DAILY))
        val entries = m.generateScheduleEntries(startDateRange = start, days = 2)
        assertTrue(entries.all { it.userId == "usr_1" })
        assertTrue(entries.all { it.medicineId == "med_1" })
    }

    // ───────────────────────────────────────────────────────────────
    // 11. EVERY_X_HOURS frequency
    // ───────────────────────────────────────────────────────────────

    @Test
    fun everyXHours_generatesIntervalsThroughoutDay() {
        // Start date in future so no "skip past reminders" interference
        val start = LocalDate.of(2030, 1, 1)
        val m = med(
            Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = 4),
            times = listOf(LocalTime.of(8, 0)),
            start = start
        )
        // 1 day (days = 0)
        val entries = m.generateScheduleEntries(startDateRange = start, days = 0)
        val times = entries.map { it.scheduledDateTime.toLocalTime() }

        // Starting at 08:00 every 4 hours: 08:00, 12:00, 16:00, 20:00 -> 4 slots
        assertEquals(4, entries.size)
        assertEquals(
            listOf(LocalTime.of(8, 0), LocalTime.of(12, 0), LocalTime.of(16, 0), LocalTime.of(20, 0)),
            times
        )
    }

    @Test
    fun everyXHours_defaultsTo4HoursWhenIntervalNull() {
        val start = LocalDate.of(2030, 1, 1)
        val m = med(
            Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = null),
            times = listOf(LocalTime.of(6, 0)),
            start = start
        )
        // Interval null -> default 4. Starting at 06:00 -> 06:00, 10:00, 14:00, 18:00, 22:00 -> 5 slots
        val entries = m.generateScheduleEntries(startDateRange = start, days = 0)
        val times = entries.map { it.scheduledDateTime.toLocalTime() }
        assertEquals(5, entries.size)
        assertEquals(
            listOf(LocalTime.of(6, 0), LocalTime.of(10, 0), LocalTime.of(14, 0), LocalTime.of(18, 0), LocalTime.of(22, 0)),
            times
        )
    }

    @Test
    fun everyXHours_sixHourIntervalSpansFourSlots() {
        val start = LocalDate.of(2030, 1, 1)
        val m = med(
            Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = 6),
            times = listOf(LocalTime.of(0, 0)),
            start = start
        )
        // 00:00, 06:00, 12:00, 18:00 -> 4 slots
        val entries = m.generateScheduleEntries(startDateRange = start, days = 0)
        assertEquals(4, entries.size)
        assertEquals(
            listOf(LocalTime.of(0, 0), LocalTime.of(6, 0), LocalTime.of(12, 0), LocalTime.of(18, 0)),
            entries.map { it.scheduledDateTime.toLocalTime() }
        )
    }

    @Test
    fun everyXHours_crossesMidnightWithoutDriftOrTruncation() {
        val start = LocalDate.of(2030, 1, 1)
        val m = med(
            Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = 4),
            times = listOf(LocalTime.of(22, 0)),
            start = start
        )
        // 2 days (days = 1): Jan 1 and Jan 2
        val entries = m.generateScheduleEntries(startDateRange = start, days = 1)
        assertEquals(7, entries.size)
        val expectedDateTimes = listOf(
            start.atTime(22, 0),
            start.plusDays(1).atTime(2, 0),
            start.plusDays(1).atTime(6, 0),
            start.plusDays(1).atTime(10, 0),
            start.plusDays(1).atTime(14, 0),
            start.plusDays(1).atTime(18, 0),
            start.plusDays(1).atTime(22, 0)
        )
        assertEquals(expectedDateTimes, entries.map { it.scheduledDateTime })
    }

    @Test
    fun everyXHours_continuousEightHourIntervalAcrossThreeDays() {
        val start = LocalDate.of(2030, 1, 1)
        val m = med(
            Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = 8),
            times = listOf(LocalTime.of(8, 0)),
            start = start
        )
        // 3 days (days = 2): Jan 1, Jan 2, Jan 3
        val entries = m.generateScheduleEntries(startDateRange = start, days = 2)
        assertEquals(8, entries.size)
        val expectedDateTimes = listOf(
            start.atTime(8, 0),
            start.atTime(16, 0),
            start.plusDays(1).atTime(0, 0), // Midnight transition preserved
            start.plusDays(1).atTime(8, 0),
            start.plusDays(1).atTime(16, 0),
            start.plusDays(2).atTime(0, 0), // Midnight transition preserved
            start.plusDays(2).atTime(8, 0),
            start.plusDays(2).atTime(16, 0)
        )
        assertEquals(expectedDateTimes, entries.map { it.scheduledDateTime })
    }

    // ───────────────────────────────────────────────────────────────
    // 7. CUSTOM multi-week frequency
    // ───────────────────────────────────────────────────────────────

    @Test
    fun customRecurrence_everyTwoWeeks_alternatingWeeksMatchingSelectedDays() {
        val startMonday = LocalDate.of(2026, 10, 5) // Monday
        val m = med(
            Frequency(
                pattern = FrequencyPattern.CUSTOM,
                intervalWeeks = 2,
                selectedDaysOfWeek = listOf(DayOfWeek.MONDAY.value, DayOfWeek.THURSDAY.value)
            ),
            start = startMonday
        )

        // Week 0: Oct 5 (Mon) to Oct 11 (Sun) -> ACTIVE
        assertTrue(m.shouldTakeOnDate(LocalDate.of(2026, 10, 5)))  // Mon -> take
        assertFalse(m.shouldTakeOnDate(LocalDate.of(2026, 10, 6))) // Tue -> no
        assertTrue(m.shouldTakeOnDate(LocalDate.of(2026, 10, 8)))  // Thu -> take
        assertFalse(m.shouldTakeOnDate(LocalDate.of(2026, 10, 9))) // Fri -> no

        // Week 1: Oct 12 (Mon) to Oct 18 (Sun) -> OFF WEEK
        assertFalse(m.shouldTakeOnDate(LocalDate.of(2026, 10, 12))) // Mon -> off
        assertFalse(m.shouldTakeOnDate(LocalDate.of(2026, 10, 15))) // Thu -> off

        // Week 2: Oct 19 (Mon) to Oct 25 (Sun) -> ACTIVE
        assertTrue(m.shouldTakeOnDate(LocalDate.of(2026, 10, 19)))  // Mon -> take
        assertTrue(m.shouldTakeOnDate(LocalDate.of(2026, 10, 22)))  // Thu -> take

        // Week 3: Oct 26 (Mon) to Nov 1 (Sun) -> OFF WEEK
        assertFalse(m.shouldTakeOnDate(LocalDate.of(2026, 10, 26))) // Mon -> off
    }

    @Test
    fun customRecurrence_midweekStartDate_anchorsWeek0ToStartWeekMonday() {
        val startWednesday = LocalDate.of(2026, 10, 7) // Wednesday
        val m = med(
            Frequency(
                pattern = FrequencyPattern.CUSTOM,
                intervalWeeks = 2,
                selectedDaysOfWeek = listOf(DayOfWeek.FRIDAY.value)
            ),
            start = startWednesday
        )

        // Week 0 Friday: Oct 9 -> ACTIVE
        assertTrue(m.shouldTakeOnDate(LocalDate.of(2026, 10, 9)))

        // Week 1 Friday: Oct 16 -> OFF
        assertFalse(m.shouldTakeOnDate(LocalDate.of(2026, 10, 16)))

        // Week 2 Friday: Oct 23 -> ACTIVE
        assertTrue(m.shouldTakeOnDate(LocalDate.of(2026, 10, 23)))
    }

    @Test
    fun customRecurrence_generateScheduleEntries_generatesSlotsForSelectedDaysOnly() {
        val startMonday = LocalDate.of(2028, 11, 6) // Future Monday
        val m = med(
            Frequency(
                pattern = FrequencyPattern.CUSTOM,
                intervalWeeks = 2,
                selectedDaysOfWeek = listOf(DayOfWeek.MONDAY.value, DayOfWeek.WEDNESDAY.value)
            ),
            times = listOf(LocalTime.of(8, 0)),
            start = startMonday
        )

        // Span 14 days (15 days total: Nov 6 to Nov 20 inclusive)
        val entries = m.generateScheduleEntries(startDateRange = startMonday, days = 14)
        // Week 0: Nov 6 (Mon), Nov 8 (Wed)
        // Week 1: None
        // Week 2: Nov 20 (Mon)
        // Total = 3 entries
        assertEquals(3, entries.size)
        val dates = entries.map { it.scheduledDateTime.toLocalDate() }
        assertEquals(
            listOf(
                LocalDate.of(2028, 11, 6),
                LocalDate.of(2028, 11, 8),
                LocalDate.of(2028, 11, 20)
            ),
            dates
        )
    }

    @Test
    fun generateScheduleEntries_futureStartDateBeyond30Days_generatesFullWindowStartingFromStartDate() {
        // Guard: Verify ScheduleRecurrenceEngine generates full window for future-dated medicines beyond 30 days rather than returning empty list (#BUG-RECURRENCE-FUTURE-START)
        val today = LocalDate.of(2028, 11, 8)
        val futureStart = today.plusDays(40)
        val m = med(
            freq = Frequency(FrequencyPattern.DAILY),
            times = listOf(LocalTime.of(8, 0)),
            start = futureStart
        )

        val entries = m.generateScheduleEntries(startDateRange = today, days = 30)
        assertEquals(31, entries.size)
        assertEquals(futureStart, entries.first().scheduledDateTime.toLocalDate())
        assertEquals(futureStart.plusDays(30), entries.last().scheduledDateTime.toLocalDate())
    }

    @Test
    fun generateScheduleEntries_futureStartDateWithin30Days_generatesEntriesUpToRangeEnd() {
        // Guard: Verify ScheduleRecurrenceEngine generates entries within range for future-dated medicines starting within the active window (#BUG-RECURRENCE-FUTURE-START)
        val today = LocalDate.of(2028, 11, 8)
        val futureStart = today.plusDays(15)
        val m = med(
            freq = Frequency(FrequencyPattern.DAILY),
            times = listOf(LocalTime.of(8, 0)),
            start = futureStart
        )

        val entries = m.generateScheduleEntries(startDateRange = today, days = 30)
        assertEquals(16, entries.size)
        assertEquals(futureStart, entries.first().scheduledDateTime.toLocalDate())
        assertEquals(today.plusDays(30), entries.last().scheduledDateTime.toLocalDate())
    }

    @Test
    fun generateScheduleEntries_futureStartDateWithExplicitEndDate_clampsToEndDate() {
        // Guard: Verify explicit endDate properly clamps the generation window for future-dated medicines
        val today = LocalDate.of(2028, 11, 8)
        val futureStart = today.plusDays(10)
        val explicitEnd = futureStart.plusDays(5)
        val m = med(
            freq = Frequency(FrequencyPattern.DAILY),
            times = listOf(LocalTime.of(8, 0)),
            start = futureStart,
            end = explicitEnd
        )

        val entries = m.generateScheduleEntries(startDateRange = today, days = 30)
        assertEquals(6, entries.size)
        assertEquals(futureStart, entries.first().scheduledDateTime.toLocalDate())
        assertEquals(explicitEnd, entries.last().scheduledDateTime.toLocalDate())
    }

    // ───────────────────────────────────────────────────────────────
    // 12. Rolling Interval Intake (#119)
    // ───────────────────────────────────────────────────────────────

    @Test
    fun getRollingIntervalMinutes_dailyRegimens() {
        // Daily with 1 slot -> 1440 mins (24h)
        val m1 = med(
            freq = Frequency(FrequencyPattern.DAILY, isRollingInterval = true),
            times = listOf(LocalTime.of(8, 0))
        )
        assertEquals(1440L, com.example.dosezy.domain.ScheduleRecurrenceEngine.getRollingIntervalMinutes(m1))

        // Daily with 2 slots -> 720 mins (12h)
        val m2 = med(
            freq = Frequency(FrequencyPattern.DAILY, isRollingInterval = true),
            times = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0))
        )
        assertEquals(720L, com.example.dosezy.domain.ScheduleRecurrenceEngine.getRollingIntervalMinutes(m2))

        // Daily with 3 slots -> 480 mins (8h)
        val m3 = med(
            freq = Frequency(FrequencyPattern.DAILY, isRollingInterval = true),
            times = listOf(LocalTime.of(8, 0), LocalTime.of(14, 0), LocalTime.of(20, 0))
        )
        assertEquals(480L, com.example.dosezy.domain.ScheduleRecurrenceEngine.getRollingIntervalMinutes(m3))
    }

    @Test
    fun getRollingIntervalMinutes_everyXHoursAndDays() {
        val mHours = med(
            freq = Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = 6, isRollingInterval = true),
            times = listOf(LocalTime.of(8, 0))
        )
        assertEquals(360L, com.example.dosezy.domain.ScheduleRecurrenceEngine.getRollingIntervalMinutes(mHours))

        val mDays = med(
            freq = Frequency(FrequencyPattern.EVERY_X_DAYS, intervalDays = 3, isRollingInterval = true),
            times = listOf(LocalTime.of(8, 0))
        )
        assertEquals(4320L, com.example.dosezy.domain.ScheduleRecurrenceEngine.getRollingIntervalMinutes(mDays))
    }

    @Test
    fun getRollingIntervalMinutes_disabledWhenRollingIsFalse() {
        val mDailyDisabled = med(
            freq = Frequency(FrequencyPattern.DAILY, isRollingInterval = false),
            times = listOf(LocalTime.of(8, 0))
        )
        org.junit.Assert.assertNull(com.example.dosezy.domain.ScheduleRecurrenceEngine.getRollingIntervalMinutes(mDailyDisabled))

        val mAsNeeded = med(
            freq = Frequency(FrequencyPattern.AS_NEEDED, isRollingInterval = true),
            times = emptyList()
        )
        org.junit.Assert.assertNull(com.example.dosezy.domain.ScheduleRecurrenceEngine.getRollingIntervalMinutes(mAsNeeded))
    }

    @Test
    fun generateRollingScheduleEntries_spacesAccuratelyFromDynamicAnchor() {
        val m = med(
            freq = Frequency(FrequencyPattern.DAILY, isRollingInterval = true),
            times = listOf(LocalTime.of(8, 0))
        )
        // Anchor at 13:45 on Dec 1 (e.g. dose taken late at 13:45, next dose projected at 13:45 Dec 2)
        val anchor = java.time.LocalDateTime.of(2027, 12, 2, 13, 45, 0)
        val entries = com.example.dosezy.domain.ScheduleRecurrenceEngine.generateRollingScheduleEntries(
            medicine = m,
            anchorDateTime = anchor,
            daysCount = 5
        )

        assertEquals(6, entries.size) // Dec 2, 3, 4, 5, 6, 7
        assertEquals(anchor, entries[0].scheduledDateTime)
        assertEquals(anchor.plusDays(1), entries[1].scheduledDateTime)
        assertEquals(anchor.plusDays(2), entries[2].scheduledDateTime)
        assertEquals(LocalTime.of(13, 45), entries[0].scheduledDateTime.toLocalTime())
        assertEquals(LocalTime.of(13, 45), entries[1].scheduledDateTime.toLocalTime())
    }

    @Test
    fun generateRollingScheduleEntries_clampsToEndDate() {
        val m = med(
            freq = Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = 8, isRollingInterval = true),
            times = listOf(LocalTime.of(8, 0)),
            end = LocalDate.of(2027, 12, 3)
        )
        val anchor = java.time.LocalDateTime.of(2027, 12, 1, 8, 0, 0)
        val entries = com.example.dosezy.domain.ScheduleRecurrenceEngine.generateRollingScheduleEntries(
            medicine = m,
            anchorDateTime = anchor,
            daysCount = 30
        )

        // Dec 1: 08:00, 16:00
        // Dec 2: 00:00, 08:00, 16:00
        // Dec 3: 00:00, 08:00, 16:00
        assertEquals(8, entries.size)
        assertTrue(entries.all { !it.scheduledDateTime.toLocalDate().isAfter(LocalDate.of(2027, 12, 3)) })
    }

    // ───────────────────────────────────────────────────────────────
    // 12. CYCLICAL frequency (take X days, pause Y days) (#141)
    // ───────────────────────────────────────────────────────────────

    @Test
    fun cyclicalMedicine_21_7_generatesEntriesOnlyOnActiveDays() {
        val startDate = LocalDate.of(2026, 1, 1)
        val m = med(
            freq = Frequency(
                pattern = FrequencyPattern.CYCLICAL,
                cycleActiveDays = 21,
                cycleRestDays = 7
            ),
            times = listOf(LocalTime.of(9, 0)),
            start = startDate
        )

        // Generate for 28 days (days = 27 inclusive, so Jan 1 to Jan 28)
        val entries = m.generateScheduleEntries(startDateRange = startDate, days = 27)

        // 21 active days in first 28-day cycle
        assertEquals(21, entries.size)

        // Days 1 through 21 (Jan 1 - Jan 21) must be active
        for (day in 1..21) {
            val date = startDate.plusDays((day - 1).toLong())
            assertTrue("Day $day ($date) should be active", m.shouldTakeOnDate(date))
        }

        // Days 22 through 28 (Jan 22 - Jan 28) must be break/rest days
        for (day in 22..28) {
            val date = startDate.plusDays((day - 1).toLong())
            assertFalse("Day $day ($date) should be a rest/break day", m.shouldTakeOnDate(date))
        }

        // Day 29 (Jan 29, cycle 2 day 1) must be active again
        val day29 = startDate.plusDays(28)
        assertTrue("Day 29 ($day29) should be active (new cycle start)", m.shouldTakeOnDate(day29))

        // Full 2 cycles (56 days, Jan 1 to Feb 25): 2 * 21 = 42 entries
        val twoCycles = m.generateScheduleEntries(startDateRange = startDate, days = 55)
        assertEquals(42, twoCycles.size)
    }

    @Test
    fun cyclicalMedicine_24_4_generatesEntriesOnlyOnActiveDays() {
        val startDate = LocalDate.of(2026, 3, 1)
        val m = med(
            freq = Frequency(
                pattern = FrequencyPattern.CYCLICAL,
                cycleActiveDays = 24,
                cycleRestDays = 4
            ),
            times = listOf(LocalTime.of(20, 0)),
            start = startDate
        )

        // 28-day cycle: 24 active, 4 rest
        val entries = m.generateScheduleEntries(startDateRange = startDate, days = 27)
        assertEquals(24, entries.size)

        // Verify day 24 is active, day 25 is rest
        val day24 = startDate.plusDays(23)
        val day25 = startDate.plusDays(24)
        assertTrue(m.shouldTakeOnDate(day24))
        assertFalse(m.shouldTakeOnDate(day25))

        // Day 29 is start of cycle 2
        val day29 = startDate.plusDays(28)
        assertTrue(m.shouldTakeOnDate(day29))
    }

    @Test
    fun cyclicalMedicine_negativeDateOffsetHandledSymmetrically() {
        val m = med(
            freq = Frequency(
                pattern = FrequencyPattern.CYCLICAL,
                cycleActiveDays = 21,
                cycleRestDays = 7
            ),
            times = listOf(LocalTime.of(8, 0)),
            start = null // No start boundary clamp, test pure cycle recurrence
        )

        // Date 1 day before reference (28-day cycle length): dayInCycle = 27, which is a rest day (21..27)
        val dayBefore = LocalDate.of(2020, 1, 1).minusDays(1)
        assertFalse(m.shouldTakeOnDate(dayBefore))

        // Date 7 days before reference: dayInCycle = 21, which is the 1st rest day
        val restDay1 = LocalDate.of(2020, 1, 1).minusDays(7)
        assertFalse(m.shouldTakeOnDate(restDay1))

        // Date 8 days before reference: dayInCycle = 20, which is the last active day
        val lastActive = LocalDate.of(2020, 1, 1).minusDays(8)
        assertTrue(m.shouldTakeOnDate(lastActive))
    }

    @Test
    fun every24Hours_preservesExactDailyAnchorWithout23hDrift() {
        val startDate = LocalDate.of(2026, 5, 1)
        val anchorTime = LocalTime.of(8, 0)
        val m = med(
            freq = Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = 24, isRollingInterval = true),
            times = listOf(anchorTime),
            start = startDate
        )

        assertEquals(1440L, com.example.dosezy.domain.ScheduleRecurrenceEngine.getRollingIntervalMinutes(m))

        val entries = com.example.dosezy.domain.ScheduleRecurrenceEngine.generateScheduleEntries(
            medicine = m,
            startDateRange = startDate,
            days = 10
        )
        assertEquals(11, entries.size)
        assertTrue(
            "Every 24h entries must stay anchored at 08:00 without drifting 1h earlier daily",
            entries.all { it.scheduledDateTime.toLocalTime() == anchorTime }
        )
    }

    @Test
    fun generateRollingScheduleEntries_30DayFiniteCourse_includesFinalDayEveningDoses() {
        val anchor = java.time.LocalDateTime.of(2027, 1, 1, 8, 0, 0)
        val endDate = anchor.toLocalDate().plusDays(30) // Jan 31
        val m = med(
            freq = Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = 8, isRollingInterval = true),
            times = listOf(LocalTime.of(8, 0)),
            start = anchor.toLocalDate(),
            end = endDate
        )

        val entries = com.example.dosezy.domain.ScheduleRecurrenceEngine.generateRollingScheduleEntries(
            medicine = m,
            anchorDateTime = anchor,
            daysCount = 30
        )

        val finalDayTimes = entries.filter { it.scheduledDateTime.toLocalDate() == endDate }.map { it.scheduledDateTime.toLocalTime() }
        assertEquals(
            "Final day on day 30 must include 00:00, 08:00, and 16:00 slots up to endDate",
            listOf(LocalTime.of(0, 0), LocalTime.of(8, 0), LocalTime.of(16, 0)),
            finalDayTimes
        )
    }

    @Test
    fun alternateWeekendScheduledTimes_appliesWeekendTimersAndRespectsPreference() {
        // Friday Jan 8, Saturday Jan 9, Sunday Jan 10, Monday Jan 11 (2027)
        val startDate = LocalDate.of(2027, 1, 8)
        val weekdayTimes = listOf(LocalTime.of(7, 30), LocalTime.of(19, 30))
        val weekendTimes = listOf(LocalTime.of(10, 0), LocalTime.of(21, 0), LocalTime.of(23, 0))
        val m = med(
            freq = Frequency(FrequencyPattern.DAILY),
            times = weekdayTimes,
            start = startDate,
            end = LocalDate.of(2027, 1, 11)
        ).copy(weekendScheduledTimes = weekendTimes)

        val satSunWeekend = setOf(java.time.DayOfWeek.SATURDAY, java.time.DayOfWeek.SUNDAY)
        val friSatWeekend = setOf(java.time.DayOfWeek.FRIDAY, java.time.DayOfWeek.SATURDAY)

        val satSunEntries = m.generateScheduleEntries(
            startDateRange = startDate,
            days = 3,
            weekendDays = satSunWeekend
        ).groupBy { it.scheduledDateTime.toLocalDate() }
            .mapValues { (_, list) -> list.map { it.scheduledDateTime.toLocalTime() } }

        assertEquals(weekdayTimes, satSunEntries[LocalDate.of(2027, 1, 8)])
        assertEquals(weekendTimes, satSunEntries[LocalDate.of(2027, 1, 9)])
        assertEquals(weekendTimes, satSunEntries[LocalDate.of(2027, 1, 10)])
        assertEquals(weekdayTimes, satSunEntries[LocalDate.of(2027, 1, 11)])

        val friSatEntries = m.generateScheduleEntries(
            startDateRange = startDate,
            days = 3,
            weekendDays = friSatWeekend
        ).groupBy { it.scheduledDateTime.toLocalDate() }
            .mapValues { (_, list) -> list.map { it.scheduledDateTime.toLocalTime() } }

        assertEquals(weekendTimes, friSatEntries[LocalDate.of(2027, 1, 8)])
        assertEquals(weekendTimes, friSatEntries[LocalDate.of(2027, 1, 9)])
        assertEquals(weekdayTimes, friSatEntries[LocalDate.of(2027, 1, 10)])
        assertEquals(weekdayTimes, friSatEntries[LocalDate.of(2027, 1, 11)])

        // Refill calculation should count 2 weekday days (2x2) + 2 weekend days (2x3) = 10 physical doses
        assertEquals(
            10,
            m.calculateRefillQuantity(
                supplyDays = 4,
                weekendDays = satSunWeekend
            )
        )
    }

    @Test
    fun multiPhaseAlternateWeekendTimes_resolvesPerPhaseWeekendTimers() {
        val phase1 = com.example.dosezy.data.model.MedicationPhase(
            phaseId = "p1",
            phaseNumber = 1,
            startDate = LocalDate.of(2027, 1, 8),  // Fri
            endDate = LocalDate.of(2027, 1, 10),   // Sun
            durationDays = 3,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            weekendScheduledTimes = listOf(LocalTime.of(10, 15)),
            timesPerDay = 1,
            dosage = 1.0
        )
        val m = med(
            freq = Frequency(FrequencyPattern.DAILY),
            times = listOf(LocalTime.of(8, 0)),
            start = LocalDate.of(2027, 1, 8),
            end = LocalDate.of(2027, 1, 10)
        ).copy(phases = listOf(phase1))

        val entries = com.example.dosezy.domain.ScheduleRecurrenceEngine.generateScheduleEntries(
            medicine = m,
            startDateRange = LocalDate.of(2027, 1, 8),
            days = 3,
            weekendDays = setOf(java.time.DayOfWeek.SATURDAY, java.time.DayOfWeek.SUNDAY)
        ).associate { it.scheduledDateTime.toLocalDate() to it.scheduledDateTime.toLocalTime() }

        assertEquals(LocalTime.of(8, 0), entries[LocalDate.of(2027, 1, 8)])
        assertEquals(LocalTime.of(10, 15), entries[LocalDate.of(2027, 1, 9)])
        assertEquals(LocalTime.of(10, 15), entries[LocalDate.of(2027, 1, 10)])
    }
}
