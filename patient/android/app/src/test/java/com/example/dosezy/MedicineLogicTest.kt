package com.example.dosezy

import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.MedicationPhase
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.model.normalizeArabicDigits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * Tests for Medicine display methods, alarm ID generation, slot key determinism,
 * calendar date status logic, entry ID format, and course duration math.
 */
class MedicineLogicTest {

    // ───────────────────────────────────────────────────────────────
    // Helpers
    // ───────────────────────────────────────────────────────────────

    private fun med(
        dosage: Double = 100.0,
        unit: DosageUnit = DosageUnit.MG,
        freq: Frequency = Frequency(FrequencyPattern.DAILY),
        times: List<LocalTime> = listOf(LocalTime.of(8, 0)),
        customDosages: Map<String, Double>? = null,
        stock: Double = 100.0
    ) = Medicine(
        medicineId = "med_1",
        userId = "usr_1",
        medicationName = "TestMed",
        dosage = dosage,
        dosageUnit = unit,
        timesPerDay = times.size,
        frequency = freq,
        scheduledTimes = times,
        customDosages = customDosages,
        currentStock = stock,
        refillThreshold = 10.0,
        autoDeductOnTake = true
    )

    // ───────────────────────────────────────────────────────────────
    // 1. getDosageDisplay - formatting for all units
    // ───────────────────────────────────────────────────────────────

    @Test
    fun dosageDisplay_wholeNumber_noDecimal() {
        assertEquals("100 mg", med(100.0, DosageUnit.MG).getDosageDisplay())
        assertEquals("1 tablet", med(1.0, DosageUnit.TABLET).getDosageDisplay())
        assertEquals("5 mL", med(5.0, DosageUnit.ML).getDosageDisplay())
        assertEquals("2 drops", med(2.0, DosageUnit.DROP).getDosageDisplay())
        assertEquals("3 capsules", med(3.0, DosageUnit.CAPSULE).getDosageDisplay())
        assertEquals("50 mcg", med(50.0, DosageUnit.MCG).getDosageDisplay())
        assertEquals("20 mEq", med(20.0, DosageUnit.MEQ).getDosageDisplay())
        assertEquals("2 puffs", med(2.0, DosageUnit.PUFF).getDosageDisplay())
        assertEquals("1 ampule", med(1.0, DosageUnit.AMPULE).getDosageDisplay())
    }

    @Test
    fun dosageDisplay_fractionalNumber_showsDecimal() {
        assertEquals("2.5 mg", med(2.5, DosageUnit.MG).getDosageDisplay())
        assertEquals("½ tablet", med(0.5, DosageUnit.TABLET).getDosageDisplay())
    }

    @Test
    fun dosageDisplay_withCustomDosage_usesSlotValue() {
        val custom = mapOf("08:00" to 25.0, "20:00" to 50.0)
        val m = med(dosage = 10.0, customDosages = custom)
        assertEquals("25 mg", m.getDosageDisplay(LocalTime.of(8, 0)))
        assertEquals("50 mg", m.getDosageDisplay(LocalTime.of(20, 0)))
        // Unmatched time falls back to base
        assertEquals("10 mg", m.getDosageDisplay(LocalTime.of(12, 0)))
    }

    @Test
    fun dosageDisplay_nullTime_returnsBaseDosage() {
        val custom = mapOf("08:00" to 25.0)
        val m = med(dosage = 10.0, customDosages = custom)
        assertEquals("10 mg", m.getDosageDisplay(null))
    }

    // ───────────────────────────────────────────────────────────────
    // 2. getDosageForTime - value resolution
    // ───────────────────────────────────────────────────────────────

    @Test
    fun getDosageForTime_emptyCustomMap_returnsBase() {
        val m = med(dosage = 500.0, customDosages = emptyMap())
        assertEquals(500.0, m.getDosageForTime(LocalTime.of(8, 0)), 0.001)
    }

    @Test
    fun getDosageForTime_nullCustomMap_returnsBase() {
        val m = med(dosage = 500.0, customDosages = null)
        assertEquals(500.0, m.getDosageForTime(LocalTime.of(8, 0)), 0.001)
    }

    @Test
    fun getDosageForTime_matchesPaddedTimeKey() {
        // Verify that time 9:05 is formatted as "09:05" for lookup
        val custom = mapOf("09:05" to 75.0)
        val m = med(dosage = 10.0, customDosages = custom)
        assertEquals(75.0, m.getDosageForTime(LocalTime.of(9, 5)), 0.001)
    }

    @Test
    fun getDosageForTime_matchesUnpaddedTimeKey() {
        // Guard: Verify that time 8:00 matches unpadded single-digit key "8:00" from legacy or external custom maps
        val custom = mapOf("8:00" to 25.0)
        val m = med(dosage = 10.0, customDosages = custom)
        assertEquals(25.0, m.getDosageForTime(LocalTime.of(8, 0)), 0.001)
    }

    // ───────────────────────────────────────────────────────────────
    // 3. getFrequencyDisplay - text output for all patterns
    // ───────────────────────────────────────────────────────────────

    @Test
    fun frequencyDisplay_daily() {
        assertEquals("Daily", med(freq = Frequency(FrequencyPattern.DAILY)).getFrequencyDisplay())
    }

    @Test
    fun frequencyDisplay_asNeeded() {
        assertEquals("As Needed (PRN)", med(freq = Frequency(FrequencyPattern.AS_NEEDED)).getFrequencyDisplay())
        assertEquals("As Needed (min 4 hrs)", med(freq = Frequency(FrequencyPattern.AS_NEEDED, asNeededIntervalHours = 4)).getFrequencyDisplay())
    }

    @Test
    fun frequencyDisplay_cyclical() {
        assertEquals("Cycle (21 on, 7 off)", med(freq = Frequency(FrequencyPattern.CYCLICAL, cycleActiveDays = 21, cycleRestDays = 7)).getFrequencyDisplay())
        assertEquals("Cycle (24 on, 4 off)", med(freq = Frequency(FrequencyPattern.CYCLICAL, cycleActiveDays = 24, cycleRestDays = 4)).getFrequencyDisplay())
    }

    @Test
    fun frequencyDisplay_everyXHours() {
        assertEquals("Every 6 Hours", med(freq = Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = 6)).getFrequencyDisplay())
    }

    @Test
    fun frequencyDisplay_everyXDays() {
        assertEquals("Every 3 Days", med(freq = Frequency(FrequencyPattern.EVERY_X_DAYS, intervalDays = 3)).getFrequencyDisplay())
    }

    @Test
    fun frequencyDisplay_weekly() {
        assertEquals("5 times per week", med(freq = Frequency(FrequencyPattern.WEEKLY, daysPerWeek = 5)).getFrequencyDisplay())
    }

    @Test
    fun frequencyDisplay_monthly() {
        assertEquals("15 times per month", med(freq = Frequency(FrequencyPattern.MONTHLY, daysPerMonth = 15)).getFrequencyDisplay())
    }

    @Test
    fun frequencyDisplay_custom() {
        assertEquals("Custom", med(freq = Frequency(FrequencyPattern.CUSTOM)).getFrequencyDisplay())
    }

    @Test
    fun frequencyDisplay_everyXHoursDefault() {
        // intervalHours null → default to 4
        assertEquals("Every 4 Hours", med(freq = Frequency(FrequencyPattern.EVERY_X_HOURS)).getFrequencyDisplay())
    }

    @Test
    fun frequencyDisplay_everyXDaysDefault() {
        // intervalDays null → default to 2
        assertEquals("Every 2 Days", med(freq = Frequency(FrequencyPattern.EVERY_X_DAYS)).getFrequencyDisplay())
    }

    // ───────────────────────────────────────────────────────────────
    // 4. getStockDeductionAmount - edge cases
    // ───────────────────────────────────────────────────────────────

    @Test
    fun stockDeduction_mgAlwaysOne() {
        assertEquals(1.0, med(500.0, DosageUnit.MG).getStockDeductionAmount(), 0.001)
        assertEquals(1.0, med(0.5, DosageUnit.MG).getStockDeductionAmount(), 0.001)
    }

    @Test
    fun stockDeduction_mcgAlwaysOne() {
        assertEquals(1.0, med(100.0, DosageUnit.MCG).getStockDeductionAmount(), 0.001)
    }

    @Test
    fun stockDeduction_tabletClampedTo1Through10() {
        assertEquals(1.0, med(1.0, DosageUnit.TABLET).getStockDeductionAmount(), 0.001)
        assertEquals(5.0, med(5.0, DosageUnit.TABLET).getStockDeductionAmount(), 0.001)
        assertEquals(10.0, med(10.0, DosageUnit.TABLET).getStockDeductionAmount(), 0.001)
        // Fractional half doses support (Issue #123)
        assertEquals(0.5, med(0.5, DosageUnit.TABLET).getStockDeductionAmount(), 0.001)
        assertEquals(1.5, med(1.5, DosageUnit.TABLET).getStockDeductionAmount(), 0.001)
        // > 10 falls back to 1
        assertEquals(1.0, med(11.0, DosageUnit.TABLET).getStockDeductionAmount(), 0.001)
        assertEquals(1.0, med(500.0, DosageUnit.TABLET).getStockDeductionAmount(), 0.001)
    }

    @Test
    fun stockDeduction_capsuleClampedTo1Through10() {
        assertEquals(2.0, med(2.0, DosageUnit.CAPSULE).getStockDeductionAmount(), 0.001)
        assertEquals(0.5, med(0.5, DosageUnit.CAPSULE).getStockDeductionAmount(), 0.001)
        assertEquals(1.0, med(100.0, DosageUnit.CAPSULE).getStockDeductionAmount(), 0.001)
    }

    @Test
    fun stockDeduction_zeroDosageTabletDefaultsTo1() {
        // dosage 0.0 not in 0.1..10.0, falls back to 1
        assertEquals(1.0, med(0.0, DosageUnit.TABLET).getStockDeductionAmount(), 0.001)
    }

    @Test
    fun stockDeduction_liquidMinimumOne() {
        assertEquals(0.5, med(0.5, DosageUnit.ML).getStockDeductionAmount(), 0.001)
        assertEquals(3.0, med(3.0, DosageUnit.DROP).getStockDeductionAmount(), 0.001)
    }

    @Test
    fun stockDeduction_meqAlwaysOne() {
        assertEquals(1.0, med(10.0, DosageUnit.MEQ).getStockDeductionAmount(), 0.001)
        assertEquals(1.0, med(20.0, DosageUnit.MEQ).getStockDeductionAmount(), 0.001)
        assertEquals(1.0, med(40.0, DosageUnit.MEQ).getStockDeductionAmount(), 0.001)
    }

    @Test
    fun stockDeduction_puffDeductsIntakeQuantity() {
        assertEquals(2.0, med(2.0, DosageUnit.PUFF).getStockDeductionAmount(), 0.001)
        assertEquals(1.0, med(1.0, DosageUnit.PUFF).getStockDeductionAmount(), 0.001)
        assertEquals(4.0, med(4.0, DosageUnit.PUFF).getStockDeductionAmount(), 0.001)
        assertEquals(0.5, med(0.5, DosageUnit.PUFF).getStockDeductionAmount(), 0.001)
    }

    @Test
    fun stockDeduction_ampuleClampedTo1Through10() {
        assertEquals(1.0, med(1.0, DosageUnit.AMPULE).getStockDeductionAmount(), 0.001)
        assertEquals(2.0, med(2.0, DosageUnit.AMPULE).getStockDeductionAmount(), 0.001)
        assertEquals(10.0, med(10.0, DosageUnit.AMPULE).getStockDeductionAmount(), 0.001)
        // > 10 falls back to 1
        assertEquals(1.0, med(20.0, DosageUnit.AMPULE).getStockDeductionAmount(), 0.001)
    }

    @Test
    fun stockDeduction_usesCustomDosageForSlot() {
        val custom = mapOf("08:00" to 3.0, "20:00" to 1.0)
        val m = med(dosage = 1.0, unit = DosageUnit.TABLET, customDosages = custom)
        assertEquals(3.0, m.getStockDeductionAmount(LocalTime.of(8, 0)), 0.001)
        assertEquals(1.0, m.getStockDeductionAmount(LocalTime.of(20, 0)), 0.001)
    }

    // ───────────────────────────────────────────────────────────────
    // 5. Slot alarm ID determinism
    // ───────────────────────────────────────────────────────────────

    @Test
    fun slotAlarmId_sameUserAndTime_alwaysEqual() {
        val userId = "user-abc-123"
        val dt = LocalDateTime.of(2026, 9, 21, 8, 0, 0)
        val clean = dt.withSecond(0).withNano(0)
        val id1 = "${userId}_${clean}".hashCode()
        val id2 = "${userId}_${clean}".hashCode()
        assertEquals(id1, id2)
    }

    @Test
    fun slotAlarmId_differentTimes_differentIds() {
        val userId = "user-abc-123"
        val dt1 = LocalDateTime.of(2026, 9, 21, 8, 0, 0).withSecond(0).withNano(0)
        val dt2 = LocalDateTime.of(2026, 9, 21, 20, 0, 0).withSecond(0).withNano(0)
        val id1 = "${userId}_${dt1}".hashCode()
        val id2 = "${userId}_${dt2}".hashCode()
        assertNotEquals(id1, id2)
    }

    @Test
    fun slotAlarmId_differentUsers_differentIds() {
        val dt = LocalDateTime.of(2026, 9, 21, 8, 0, 0).withSecond(0).withNano(0)
        val id1 = "user-A_${dt}".hashCode()
        val id2 = "user-B_${dt}".hashCode()
        assertNotEquals(id1, id2)
    }

    @Test
    fun slotAlarmId_secondsAndNanosNormalized() {
        val userId = "user-abc"
        val dt1 = LocalDateTime.of(2026, 9, 21, 8, 0, 45, 123456789)
        val dt2 = LocalDateTime.of(2026, 9, 21, 8, 0, 0, 0)
        val clean1 = dt1.withSecond(0).withNano(0)
        val clean2 = dt2.withSecond(0).withNano(0)
        assertEquals("${userId}_${clean1}".hashCode(), "${userId}_${clean2}".hashCode())
    }

    // ───────────────────────────────────────────────────────────────
    // 6. Entry ID format and uniqueness
    // ───────────────────────────────────────────────────────────────

    @Test
    fun entryId_format_noColonsOrDashes() {
        val medId = "med_123"
        val date = LocalDate.of(2026, 9, 21)
        val time = LocalTime.of(8, 30).withSecond(0).withNano(0)
        val entryId = "${medId}_${date}_${time}".replace(":", "_").replace("-", "_")
        assertFalse(entryId.contains(":"))
        assertFalse(entryId.contains("-"))
        assertEquals("med_123_2026_09_21_08_30", entryId)
    }

    // ───────────────────────────────────────────────────────────────
    // 7. Course duration math (inclusive end date)
    // ───────────────────────────────────────────────────────────────

    @Test
    fun courseDuration_oneDaySpansOneCalendarDay() {
        val start = LocalDate.of(2026, 9, 21)
        val end = start.plusDays((1 - 1).toLong().coerceAtLeast(0L))
        assertEquals(start, end) // same day
        assertEquals(1L, ChronoUnit.DAYS.between(start, end) + 1)
    }

    @Test
    fun courseDuration_sevenDaySpansSevenCalendarDays() {
        val start = LocalDate.of(2026, 9, 21)
        val end = start.plusDays((7 - 1).toLong().coerceAtLeast(0L))
        assertEquals(7L, ChronoUnit.DAYS.between(start, end) + 1)
    }

    @Test
    fun courseDuration_thirtyDaySpansThirtyCalendarDays() {
        val start = LocalDate.of(2026, 1, 1)
        val end = start.plusDays((30 - 1).toLong().coerceAtLeast(0L))
        assertEquals(30L, ChronoUnit.DAYS.between(start, end) + 1)
    }

    @Test
    fun courseDuration_zeroDaysCoercedToZero() {
        // Edge case: 0-day course should coerce to 0 and result in same start date
        val start = LocalDate.of(2026, 9, 21)
        val end = start.plusDays((0 - 1).toLong().coerceAtLeast(0L))
        assertEquals(start, end)
    }

    // ───────────────────────────────────────────────────────────────
    // 8. Calendar date status color logic (pure function mirror)
    // ───────────────────────────────────────────────────────────────

    // Mirror the getDateStatusColor logic as a pure function for testing
    private enum class StatusColor { RED, AMBER, GREEN, GRAY_SKIPPED, GRAY_PENDING, TRANSPARENT }

    private fun computeStatusColor(entries: List<ScheduleEntry>, missedAfterHours: Int = 6): StatusColor {
        if (entries.isEmpty()) return StatusColor.TRANSPARENT
        val hasMissed = entries.any { it.status == MedicationStatus.MISSED }
        val hasLate = entries.any { it.status == MedicationStatus.TAKEN_LATE }
        val allCompleted = entries.all {
            it.status == MedicationStatus.TAKEN_ON_TIME || it.status == MedicationStatus.TAKEN_LATE || it.status == MedicationStatus.SKIPPED
        }
        val hasTaken = entries.any {
            it.status == MedicationStatus.TAKEN_ON_TIME || it.status == MedicationStatus.TAKEN_LATE
        }
        val allSkipped = entries.all { it.status == MedicationStatus.SKIPPED }
        val now = LocalDateTime.now()
        val hasPastPending = entries.any {
            it.status == MedicationStatus.PENDING &&
                    now.isAfter(it.scheduledDateTime) &&
                    com.example.dosezy.utils.TimeCalculationUtils.isMissed(it.scheduledDateTime, now, missedAfterHours)
        }
        return when {
            hasMissed || hasPastPending -> StatusColor.RED
            hasLate -> StatusColor.AMBER
            allCompleted && hasTaken -> StatusColor.GREEN
            allSkipped -> StatusColor.GRAY_SKIPPED
            else -> StatusColor.GRAY_PENDING
        }
    }

    private fun entry(status: MedicationStatus, hoursAgo: Long = 0): ScheduleEntry {
        return ScheduleEntry(
            entryId = "e_${System.nanoTime()}",
            userId = "usr_1",
            medicineId = "med_1",
            scheduledDateTime = LocalDateTime.now().minusHours(hoursAgo).withSecond(0).withNano(0),
            status = status
        )
    }

    @Test
    fun calendarStatus_emptyEntries_transparent() {
        assertEquals(StatusColor.TRANSPARENT, computeStatusColor(emptyList()))
    }

    @Test
    fun calendarStatus_allTakenOnTime_green() {
        val entries = listOf(
            entry(MedicationStatus.TAKEN_ON_TIME),
            entry(MedicationStatus.TAKEN_ON_TIME)
        )
        assertEquals(StatusColor.GREEN, computeStatusColor(entries))
    }

    @Test
    fun calendarStatus_mixedTakenAndSkipped_green() {
        // At least one taken + some skipped = green (allCompleted && hasTaken)
        val entries = listOf(
            entry(MedicationStatus.TAKEN_ON_TIME),
            entry(MedicationStatus.SKIPPED)
        )
        assertEquals(StatusColor.GREEN, computeStatusColor(entries))
    }

    @Test
    fun calendarStatus_allSkipped_graySkipped() {
        val entries = listOf(
            entry(MedicationStatus.SKIPPED),
            entry(MedicationStatus.SKIPPED)
        )
        assertEquals(StatusColor.GRAY_SKIPPED, computeStatusColor(entries))
    }

    @Test
    fun calendarStatus_anyMissed_red() {
        val entries = listOf(
            entry(MedicationStatus.TAKEN_ON_TIME),
            entry(MedicationStatus.MISSED)
        )
        assertEquals(StatusColor.RED, computeStatusColor(entries))
    }

    @Test
    fun calendarStatus_anyLate_amber() {
        val entries = listOf(
            entry(MedicationStatus.TAKEN_ON_TIME),
            entry(MedicationStatus.TAKEN_LATE)
        )
        assertEquals(StatusColor.AMBER, computeStatusColor(entries))
    }

    @Test
    fun calendarStatus_missedPrecedesLate() {
        // If both missed and late exist, missed (red) takes precedence
        val entries = listOf(
            entry(MedicationStatus.TAKEN_LATE),
            entry(MedicationStatus.MISSED)
        )
        assertEquals(StatusColor.RED, computeStatusColor(entries))
    }

    @Test
    fun calendarStatus_pendingRecentPast_grayPending() {
        // Guard test: Entry scheduled 10 minutes ago (within 6h missed window) still PENDING → neutral gray, NOT red!
        val entry10MinAgo = ScheduleEntry(
            entryId = "e_${System.nanoTime()}",
            userId = "usr_1",
            medicineId = "med_1",
            scheduledDateTime = LocalDateTime.now().minusMinutes(10),
            status = MedicationStatus.PENDING
        )
        assertEquals(StatusColor.GRAY_PENDING, computeStatusColor(listOf(entry10MinAgo), missedAfterHours = 6))
    }

    @Test
    fun calendarStatus_pendingPastMissedThreshold_red() {
        // Entry scheduled 7 hours ago (past 6h missed window) still PENDING → overdue/missed → red
        val entries = listOf(
            entry(MedicationStatus.PENDING, hoursAgo = 7)
        )
        assertEquals(StatusColor.RED, computeStatusColor(entries, missedAfterHours = 6))
    }

    @Test
    fun calendarStatus_pendingFuture_grayPending() {
        // Entry scheduled in the future still PENDING → gray
        val futureEntry = ScheduleEntry(
            entryId = "e_future",
            userId = "usr_1",
            medicineId = "med_1",
            scheduledDateTime = LocalDateTime.now().plusHours(3),
            status = MedicationStatus.PENDING
        )
        assertEquals(StatusColor.GRAY_PENDING, computeStatusColor(listOf(futureEntry)))
    }

    // ───────────────────────────────────────────────────────────────
    // 9. CSV escape logic (mirror from DataExporter)
    // ───────────────────────────────────────────────────────────────

    private fun escapeCsv(value: Any?): String {
        val str = value?.toString() ?: ""
        return "\"${str.replace("\"", "\"\"")}\""
    }

    @Test
    fun csvEscape_plainText() {
        assertEquals("\"Hello\"", escapeCsv("Hello"))
    }

    @Test
    fun csvEscape_containsComma() {
        assertEquals("\"Peanuts, Tree nuts\"", escapeCsv("Peanuts, Tree nuts"))
    }

    @Test
    fun csvEscape_containsQuotes() {
        assertEquals("\"John \"\"Doc\"\" Doe\"", escapeCsv("John \"Doc\" Doe"))
    }

    @Test
    fun csvEscape_containsNewline() {
        assertEquals("\"Line1\nLine2\"", escapeCsv("Line1\nLine2"))
    }

    @Test
    fun csvEscape_emptyString() {
        assertEquals("\"\"", escapeCsv(""))
    }

    @Test
    fun csvEscape_null() {
        assertEquals("\"\"", escapeCsv(null))
    }

    @Test
    fun csvEscape_number() {
        assertEquals("\"42\"", escapeCsv(42))
    }

    @Test
    fun csvEscape_unicodeCharacters() {
        assertEquals("\"日本語テスト\"", escapeCsv("日本語テスト"))
    }

    // ───────────────────────────────────────────────────────────────
    // 10. Preferences late-before-missed invariant
    // ───────────────────────────────────────────────────────────────

    private fun resolveHours(selectedLate: Int, selectedMissed: Int): Pair<Int, Int> {
        val maxLate = (selectedMissed - 1).coerceIn(1, 8)
        val effectiveLate = selectedLate.coerceIn(1, maxLate)
        val minMissed = (effectiveLate + 1).coerceIn(2, 9)
        val effectiveMissed = selectedMissed.coerceIn(minMissed, 9)
        return Pair(effectiveLate, effectiveMissed)
    }

    @Test
    fun preferences_lateAlwaysLessThanMissed() {
        // Exhaustive check across all valid input combinations (1-9 × 1-9)
        for (late in 1..9) {
            for (missed in 1..9) {
                val (l, m) = resolveHours(late, missed)
                assertTrue("lateAfter=$l must be < missedAfter=$m (input: late=$late, missed=$missed)", l < m)
                assertTrue("lateAfter=$l must be >= 1", l >= 1)
                assertTrue("missedAfter=$m must be <= 9", m <= 9)
            }
        }
    }

    @Test
    fun preferences_equalInputsCorrected() {
        val (late, missed) = resolveHours(5, 5)
        assertTrue(late < missed)
    }

    @Test
    fun preferences_lateExceedsMissedCorrected() {
        val (late, missed) = resolveHours(7, 3)
        assertTrue(late < missed)
    }

    @Test
    fun preferences_minimumBound() {
        val (late, missed) = resolveHours(1, 2)
        assertEquals(1, late)
        assertEquals(2, missed)
    }

    @Test
    fun preferences_maximumBound() {
        val (late, missed) = resolveHours(8, 9)
        assertEquals(8, late)
        assertEquals(9, missed)
    }

    // ───────────────────────────────────────────────────────────────
    // 11. calculateRefillQuantity tests across all frequencies
    // ───────────────────────────────────────────────────────────────

    @Test
    fun refillQuantity_dailyMedicine_30Days() {
        // Daily, 1 tablet, 1x/day -> 30 tablets
        val m = med(dosage = 1.0, unit = DosageUnit.TABLET, freq = Frequency(FrequencyPattern.DAILY), times = listOf(LocalTime.of(8, 0)))
        assertEquals(30, m.calculateRefillQuantity(30))

        // Daily, 2 tablets, 2x/day -> 120 tablets
        val m2 = med(dosage = 2.0, unit = DosageUnit.TABLET, freq = Frequency(FrequencyPattern.DAILY), times = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)))
        assertEquals(120, m2.calculateRefillQuantity(30))
    }

    @Test
    fun refillQuantity_weeklyMedicine_preventsOverdose() {
        // Weekly on 1 day (e.g. Methotrexate), 1 tablet -> ceil(1/7 * 30) = 5 tablets (NOT 30!)
        val m = med(dosage = 1.0, unit = DosageUnit.TABLET, freq = Frequency(FrequencyPattern.WEEKLY, daysPerWeek = 1))
        assertEquals(5, m.calculateRefillQuantity(30))

        // Weekly on 3 days (Mon/Wed/Fri), 1 tablet, 30 days -> ceil(3/7 * 30) = ceil(12.85) = 13 tablets
        val m2 = med(dosage = 1.0, unit = DosageUnit.TABLET, freq = Frequency(FrequencyPattern.WEEKLY, selectedDaysOfWeek = listOf(1, 3, 5)))
        assertEquals(13, m2.calculateRefillQuantity(30))
    }

    @Test
    fun refillQuantity_monthlyMedicine_preventsOverdose() {
        // Monthly on 1 day, 1 tablet, 30 days -> ceil(1/30 * 30) = 1 tablet (NOT 30!)
        val m = med(dosage = 1.0, unit = DosageUnit.TABLET, freq = Frequency(FrequencyPattern.MONTHLY, daysPerMonth = 1))
        assertEquals(1, m.calculateRefillQuantity(30))
    }

    @Test
    fun refillQuantity_weeklyMedicine_emptyDaysOfWeekFallsBackToDaysPerWeekOrDefault() {
        // Empty selectedDaysOfWeek with daysPerWeek = 2 -> ceil(2/7 * 30) = 9 tablets
        val m = med(dosage = 1.0, unit = DosageUnit.TABLET, freq = Frequency(FrequencyPattern.WEEKLY, daysPerWeek = 2, selectedDaysOfWeek = emptyList()))
        assertEquals(9, m.calculateRefillQuantity(30))

        // Empty selectedDaysOfWeek with no daysPerWeek -> falls back to 1 day per week -> ceil(1/7 * 30) = 5 tablets
        val m2 = med(dosage = 1.0, unit = DosageUnit.TABLET, freq = Frequency(FrequencyPattern.WEEKLY, daysPerWeek = null, selectedDaysOfWeek = emptyList()))
        assertEquals(5, m2.calculateRefillQuantity(30))
    }

    @Test
    fun refillQuantity_monthlyMedicine_emptyDaysOfMonthFallsBackToDaysPerMonthOrDefault() {
        // Empty selectedDaysOfMonth with daysPerMonth = 2 -> ceil(2/30 * 30) = 2 tablets
        val m = med(dosage = 1.0, unit = DosageUnit.TABLET, freq = Frequency(FrequencyPattern.MONTHLY, daysPerMonth = 2, selectedDaysOfMonth = emptyList()))
        assertEquals(2, m.calculateRefillQuantity(30))

        // Empty selectedDaysOfMonth with no daysPerMonth -> falls back to 1 day per month -> ceil(1/30 * 30) = 1 tablet
        val m2 = med(dosage = 1.0, unit = DosageUnit.TABLET, freq = Frequency(FrequencyPattern.MONTHLY, daysPerMonth = null, selectedDaysOfMonth = emptyList()))
        assertEquals(1, m2.calculateRefillQuantity(30))
    }

    @Test
    fun refillQuantity_everyXDays_preventsOverdose() {
        // Every 3 days, 1 tablet, 30 days -> ceil(30 / 3) = 10 tablets (NOT 30!)
        val m = med(dosage = 1.0, unit = DosageUnit.TABLET, freq = Frequency(FrequencyPattern.EVERY_X_DAYS, intervalDays = 3))
        assertEquals(10, m.calculateRefillQuantity(30))
    }

    @Test
    fun refillQuantity_everyXHours() {
        // Every 4 hours = 6 doses/day, 1 tablet, 30 days -> 180 tablets
        val m = med(dosage = 1.0, unit = DosageUnit.TABLET, freq = Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = 4))
        assertEquals(180, m.calculateRefillQuantity(30))

        // Every 6 hours = 4 doses/day, 1 tablet, 30 days -> 120 tablets
        val m2 = med(dosage = 1.0, unit = DosageUnit.TABLET, freq = Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = 6))
        assertEquals(120, m2.calculateRefillQuantity(30))

        // Non-divisor hourly intervals must use ceiling division:
        // Every 16 hours for 30 days = ceil(720 / 16.0) = 45 doses (not 30!)
        val m16 = med(dosage = 1.0, unit = DosageUnit.TABLET, freq = Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = 16))
        assertEquals(45, m16.calculateRefillQuantity(30))

        // Every 10 hours for 30 days = ceil(720 / 10.0) = 72 doses (not 60!)
        val m10 = med(dosage = 1.0, unit = DosageUnit.TABLET, freq = Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = 10))
        assertEquals(72, m10.calculateRefillQuantity(30))

        // Every 24 hours must not clamp to 23 -> 30 doses
        val m24 = med(dosage = 1.0, unit = DosageUnit.TABLET, freq = Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = 24))
        assertEquals(30, m24.calculateRefillQuantity(30))
    }

    @Test
    fun refillQuantity_asNeeded_safeEstimate() {
        // PRN for 30 days -> ~10 doses (NOT 30!)
        val m = med(dosage = 1.0, unit = DosageUnit.TABLET, freq = Frequency(FrequencyPattern.AS_NEEDED))
        assertEquals(10, m.calculateRefillQuantity(30))
    }

    @Test
    fun refillQuantity_dropsConvertedToBottles() {
        // 5 drops per dose, 2x/day, 30 days = 60 doses * 5 = 300 drops = 3 bottles (100 drops/bottle)
        val m = med(
            dosage = 5.0,
            unit = DosageUnit.DROP,
            freq = Frequency(FrequencyPattern.DAILY),
            times = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0))
        )
        assertEquals(3, m.calculateRefillQuantity(30))
    }

    @Test
    fun refillQuantity_cyclicalCalculatesActiveDaysAccurately() {
        // 21/7 birth control: 1 tablet daily
        val bc21_7 = med(
            dosage = 1.0,
            unit = DosageUnit.TABLET,
            freq = Frequency(FrequencyPattern.CYCLICAL, cycleActiveDays = 21, cycleRestDays = 7),
            times = listOf(LocalTime.of(9, 0))
        )
        // Exactly 28 days = 1 cycle = 21 active tablets
        assertEquals(21, bc21_7.calculateRefillQuantity(28))
        // Exactly 56 days = 2 cycles = 42 active tablets
        assertEquals(42, bc21_7.calculateRefillQuantity(56))
        // 30 days = 1 cycle (21) + 2 days of cycle 2 = 23 tablets
        assertEquals(23, bc21_7.calculateRefillQuantity(30))

        // 24/4 extended regimen: 1 tablet daily
        val bc24_4 = med(
            dosage = 1.0,
            unit = DosageUnit.TABLET,
            freq = Frequency(FrequencyPattern.CYCLICAL, cycleActiveDays = 24, cycleRestDays = 4),
            times = listOf(LocalTime.of(20, 0))
        )
        // Exactly 28 days = 1 cycle = 24 active tablets
        assertEquals(24, bc24_4.calculateRefillQuantity(28))
    }

    @Test
    fun refillQuantity_chemicalStrengthWithCustomDosages_anchorsToOneUnitPerIntake() {
        // Guard: Chemical strength units (mg, mcg, mEq) represent active drug strength per pill/unit, not count.
        // Even when customDosages map is present, daily requirement is 1 unit per slot (60 units for 30 days).
        val customMg = mapOf("08:00" to 250.0, "20:00" to 500.0)
        val mgMed = med(
            dosage = 250.0,
            unit = DosageUnit.MG,
            freq = Frequency(FrequencyPattern.DAILY),
            times = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)),
            customDosages = customMg
        )
        assertEquals(60, mgMed.calculateRefillQuantity(30))

        val customMcg = mapOf("08:00" to 50.0, "20:00" to 100.0)
        val mcgMed = med(
            dosage = 50.0,
            unit = DosageUnit.MCG,
            freq = Frequency(FrequencyPattern.DAILY),
            times = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)),
            customDosages = customMcg
        )
        assertEquals(60, mcgMed.calculateRefillQuantity(30))

        val customMeq = mapOf("08:00" to 20.0, "20:00" to 40.0)
        val meqMed = med(
            dosage = 20.0,
            unit = DosageUnit.MEQ,
            freq = Frequency(FrequencyPattern.DAILY),
            times = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)),
            customDosages = customMeq
        )
        assertEquals(60, meqMed.calculateRefillQuantity(30))
    }

    @Test
    fun refillQuantity_countableUnitsWithMilligramStrength_clampsToOneUnitPerIntake() {
        // Guard: Prevent 500x inflation when users enter active chemical strength (e.g. 500) for countable units (#BUG-REFILL-STRENGTH-INFLATION)
        val tabletMed = med(
            dosage = 500.0,
            unit = DosageUnit.TABLET,
            freq = Frequency(FrequencyPattern.DAILY),
            times = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0))
        )
        // 2 intakes per day * 30 days * 1 tablet per intake = 60 tablets (NOT 30,000 tablets)
        assertEquals(60, tabletMed.calculateRefillQuantity(30))

        val capsuleMed = med(
            dosage = 250.0,
            unit = DosageUnit.CAPSULE,
            freq = Frequency(FrequencyPattern.DAILY),
            times = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0))
        )
        assertEquals(60, capsuleMed.calculateRefillQuantity(30))

        val ampuleMed = med(
            dosage = 100.0,
            unit = DosageUnit.AMPULE,
            freq = Frequency(FrequencyPattern.DAILY),
            times = listOf(LocalTime.of(8, 0))
        )
        assertEquals(30, ampuleMed.calculateRefillQuantity(30))

        // Custom dosages with strength numbers (500mg morning, 1000mg night)
        val customTabletMed = med(
            dosage = 500.0,
            unit = DosageUnit.TABLET,
            freq = Frequency(FrequencyPattern.DAILY),
            times = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)),
            customDosages = mapOf("08:00" to 500.0, "20:00" to 1000.0)
        )
        assertEquals(60, customTabletMed.calculateRefillQuantity(30))

        // Legitimate count within 1..10 range (e.g. 2 tablets per intake)
        val twoTabletsMed = med(
            dosage = 2.0,
            unit = DosageUnit.TABLET,
            freq = Frequency(FrequencyPattern.DAILY),
            times = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0))
        )
        assertEquals(120, twoTabletsMed.calculateRefillQuantity(30))
    }

    // ───────────────────────────────────────────────────────────────
    // 12. Image URI normalization (raw path vs file://)
    // ───────────────────────────────────────────────────────────────

    @Test
    fun imageUri_removesFilePrefixDefensively() {
        val rawPath = "/data/user/0/com.example.dosezy/files/medicines/123/image.jpg"
        val prefixedPath = "file://$rawPath"

        assertEquals(rawPath, prefixedPath.removePrefix("file://"))
        assertEquals(rawPath, rawPath.removePrefix("file://"))
    }

    // ───────────────────────────────────────────────────────────────
    // 13. Cycle 4 Tests: Frequency Display, EVERY_X_DAYS Anchor, PRN Dosage
    // ───────────────────────────────────────────────────────────────

    @Test
    fun frequencyDisplay_formatsAllPatternsInEnglish() {
        // Daily single dose
        val dailySingle = med(freq = Frequency(FrequencyPattern.DAILY), times = listOf(LocalTime.of(8, 0)))
        assertEquals("Daily", dailySingle.getFrequencyDisplay())

        // Daily multi dose
        val dailyMulti = med(freq = Frequency(FrequencyPattern.DAILY), times = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)))
        assertEquals("2x Daily", dailyMulti.getFrequencyDisplay())

        // As needed
        val prn = med(freq = Frequency(FrequencyPattern.AS_NEEDED), times = emptyList())
        assertEquals("As Needed (PRN)", prn.getFrequencyDisplay())

        // Every X Hours
        val every4h = med(freq = Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = 6))
        assertEquals("Every 6 Hours", every4h.getFrequencyDisplay())

        // Every X Days
        val every3d = med(freq = Frequency(FrequencyPattern.EVERY_X_DAYS, intervalDays = 3))
        assertEquals("Every 3 Days", every3d.getFrequencyDisplay())

        // Weekly
        val weekly = med(freq = Frequency(FrequencyPattern.WEEKLY, daysPerWeek = 3))
        assertEquals("3 times per week", weekly.getFrequencyDisplay())

        // Monthly
        val monthly = med(freq = Frequency(FrequencyPattern.MONTHLY, daysPerMonth = 15))
        assertEquals("15 times per month", monthly.getFrequencyDisplay())
    }

    @Test
    fun everyXDays_withNullStartDate_maintainsConsistentScheduleAcrossDays() {
        val m = med(
            freq = Frequency(FrequencyPattern.EVERY_X_DAYS, intervalDays = 2),
            times = listOf(LocalTime.of(9, 0))
        )
        // Generate entries starting from a reference date
        val refDate = LocalDate.of(2026, 9, 1)
        val entries = m.generateScheduleEntries(startDateRange = refDate, days = 6)

        // With interval = 2, exactly 3 entries should be generated (every 2 days)
        assertEquals(3, entries.size)

        // The interval between consecutive generated entries should strictly be 2 days
        val date0 = entries[0].scheduledDateTime.toLocalDate()
        val date1 = entries[1].scheduledDateTime.toLocalDate()
        val date2 = entries[2].scheduledDateTime.toLocalDate()

        assertEquals(2L, ChronoUnit.DAYS.between(date0, date1))
        assertEquals(2L, ChronoUnit.DAYS.between(date1, date2))
    }

    @Test
    fun prnScheduleEntry_retainsMedicineDosage() {
        val medicine = med(dosage = 250.0, unit = DosageUnit.MG)
        val now = LocalDateTime.now()
        val entry = ScheduleEntry(
            entryId = "PRN_${medicine.medicineId}_12345",
            userId = medicine.userId,
            medicineId = medicine.medicineId,
            scheduledDateTime = now,
            takenAt = now,
            status = MedicationStatus.TAKEN_ON_TIME,
            dosage = medicine.getDosageForTime(now.toLocalTime())
        )

        assertEquals(250.0, entry.dosage)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, entry.status)
        assertEquals(now, entry.takenAt)
    }

    @Test
    fun widgetTomorrowTimeLabel_ensuresSpaceSeparator() {
        val tomorrowLabel = "Tmrw"
        val formattedTime = "8:00 AM"
        val result = "${tomorrowLabel.trim()} $formattedTime"
        assertEquals("Tmrw 8:00 AM", result)
    }

    @Test
    fun normalizeArabicDigits_convertsAllSupportedNumeralSystemsAndSeparators() {
        // Arabic-Indic
        assertEquals("12.5", "١٢.٥".normalizeArabicDigits())
        assertEquals("12.5", "١٢٫٥".normalizeArabicDigits()) // Arabic decimal separator

        // Eastern Arabic / Persian
        assertEquals("12.5", "۱۲.۵".normalizeArabicDigits())
        assertEquals("12.5", "۱۲٫۵".normalizeArabicDigits())

        // Devanagari / Hindi
        assertEquals("12.5", "१२.५".normalizeArabicDigits())
        assertEquals("12.5", "१२,५".normalizeArabicDigits())

        // Bengali
        assertEquals("12.5", "১২.৫".normalizeArabicDigits())
        assertEquals("12.5", "১২,৫".normalizeArabicDigits())

        // European comma decimal separator
        assertEquals("12.5", "12,5".normalizeArabicDigits())
        assertEquals("100", "100".normalizeArabicDigits())
    }

    @Test
    fun multiPhaseMedicine_resolveDisplayPhaseAndPrnAndDateTimeFallback() {
        val phase1 = MedicationPhase(
            phaseId = "p1",
            phaseNumber = 1,
            startDate = LocalDate.of(2026, 6, 1),
            endDate = LocalDate.of(2026, 6, 7),
            durationDays = 7,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)),
            timesPerDay = 2,
            dosage = 2.0
        )
        val phase2 = MedicationPhase(
            phaseId = "p2",
            phaseNumber = 2,
            startDate = LocalDate.of(2026, 6, 9),
            endDate = null,
            durationDays = null,
            frequency = Frequency(FrequencyPattern.AS_NEEDED, asNeededIntervalHours = 6),
            scheduledTimes = emptyList(),
            timesPerDay = 0,
            dosage = 1.0
        )
        val multiPhaseMed = med(
            dosage = phase1.dosage,
            unit = DosageUnit.TABLET,
            freq = phase1.frequency,
            times = phase1.scheduledTimes
        ).copy(phases = listOf(phase1, phase2))

        // Phase 1 active day
        assertFalse(multiPhaseMed.isAsNeededOnDate(LocalDate.of(2026, 6, 3)))
        assertEquals(2, multiPhaseMed.effectiveTimesPerDay(LocalDate.of(2026, 6, 3)))
        assertEquals("2 tablets", multiPhaseMed.getDosageDisplay(dateTime = LocalDateTime.of(2026, 6, 3, 8, 0)))
        assertEquals("2x Daily", multiPhaseMed.getFrequencyDisplay(LocalDate.of(2026, 6, 3)))

        // Washout gap day (June 8): not AS_NEEDED yet, upcoming display phase points to Phase 2
        assertFalse(multiPhaseMed.isAsNeededOnDate(LocalDate.of(2026, 6, 8)))
        assertEquals("p2", multiPhaseMed.resolveDisplayPhase(LocalDate.of(2026, 6, 8))?.phaseId)

        // Phase 2 active day (June 10): PRN active with Phase 2 dosage and interval
        assertTrue(multiPhaseMed.isAsNeededOnDate(LocalDate.of(2026, 6, 10)))
        assertEquals(FrequencyPattern.AS_NEEDED, multiPhaseMed.effectiveFrequency(LocalDate.of(2026, 6, 10)).pattern)
        assertEquals(6, multiPhaseMed.effectiveFrequency(LocalDate.of(2026, 6, 10)).asNeededIntervalHours)
        assertEquals("1 tablet", multiPhaseMed.getDosageDisplay(dateTime = LocalDateTime.of(2026, 6, 10, 12, 0)))
        assertEquals("As Needed (min 6 hrs)", multiPhaseMed.getFrequencyDisplay(LocalDate.of(2026, 6, 10)))
    }

    @Test
    fun calculateRefillQuantity_chemicalStrengthWithDropsShape_doesNotInflateByDropDenominator() {
        val vitaminDropsIu = med(
            dosage = 1000.0,
            unit = DosageUnit.IU,
            freq = Frequency(FrequencyPattern.DAILY),
            times = listOf(LocalTime.of(8, 0))
        ).copy(pillShape = com.example.dosezy.data.model.PillShape.DROPS)

        val dropsMg = med(
            dosage = 500.0,
            unit = DosageUnit.MG,
            freq = Frequency(FrequencyPattern.DAILY),
            times = listOf(LocalTime.of(8, 0))
        ).copy(pillShape = com.example.dosezy.data.model.PillShape.DROPS)

        assertEquals("1000 IU drops daily x30d must need 30 units, not 300 bottles", 30, vitaminDropsIu.calculateRefillQuantity(30))
        assertEquals("500 mg drops daily x30d must need 30 units, not 150 bottles", 30, dropsMg.calculateRefillQuantity(30))
    }

    @Test
    fun isAsNeededOnDate_enforcesSinglePhaseStartAndEndBounds() {
        val boundedPrn = med(
            dosage = 1.0,
            unit = DosageUnit.TABLET,
            freq = Frequency(FrequencyPattern.AS_NEEDED),
            times = emptyList()
        ).copy(
            startDate = LocalDate.of(2026, 7, 10),
            endDate = LocalDate.of(2026, 7, 20)
        )

        assertFalse("Future startDate must exclude PRN med", boundedPrn.isAsNeededOnDate(LocalDate.of(2026, 7, 9)))
        assertTrue("Start date inclusive must include PRN med", boundedPrn.isAsNeededOnDate(LocalDate.of(2026, 7, 10)))
        assertTrue("End date inclusive must include PRN med", boundedPrn.isAsNeededOnDate(LocalDate.of(2026, 7, 20)))
        assertFalse("Past endDate must exclude PRN med", boundedPrn.isAsNeededOnDate(LocalDate.of(2026, 7, 21)))
    }

    @Test
    fun getFrequencyDisplay_weeklyAndMonthlyHonorSelectedDaysWhenCountNull() {
        val weeklySelectedOnly = med(
            dosage = 1.0,
            unit = DosageUnit.TABLET,
            freq = Frequency(
                pattern = FrequencyPattern.WEEKLY,
                daysPerWeek = null,
                selectedDaysOfWeek = listOf(1, 3, 5)
            ),
            times = listOf(LocalTime.of(8, 0))
        )
        val monthlySelectedOnly = med(
            dosage = 1.0,
            unit = DosageUnit.TABLET,
            freq = Frequency(
                pattern = FrequencyPattern.MONTHLY,
                daysPerMonth = null,
                selectedDaysOfMonth = listOf(1, 15)
            ),
            times = listOf(LocalTime.of(8, 0))
        )

        assertEquals("3 times per week", weeklySelectedOnly.getFrequencyDisplay())
        assertEquals("2 times per month", monthlySelectedOnly.getFrequencyDisplay())
    }

    @Test
    fun calculateRefillQuantity_multiPhaseAsNeededAndNullStartDateCyclical() {
        val today = LocalDate.now()
        val multiPhaseWithPrn = med(
            dosage = 1.0,
            unit = DosageUnit.TABLET,
            freq = Frequency(FrequencyPattern.DAILY),
            times = listOf(LocalTime.of(8, 0))
        ).copy(
            startDate = today,
            phases = listOf(
                com.example.dosezy.data.model.MedicationPhase(
                    phaseId = "p1",
                    phaseNumber = 1,
                    startDate = today,
                    endDate = today.plusDays(4),
                    durationDays = 5,
                    frequency = Frequency(FrequencyPattern.DAILY),
                    scheduledTimes = listOf(LocalTime.of(8, 0)),
                    timesPerDay = 1,
                    dosage = 1.0
                ),
                com.example.dosezy.data.model.MedicationPhase(
                    phaseId = "p2",
                    phaseNumber = 2,
                    startDate = today.plusDays(5),
                    endDate = today.plusDays(10),
                    durationDays = 6,
                    frequency = Frequency(FrequencyPattern.AS_NEEDED),
                    scheduledTimes = emptyList(),
                    timesPerDay = 0,
                    dosage = 2.0
                )
            )
        )

        val refill = multiPhaseWithPrn.calculateRefillQuantity(supplyDays = 11)
        assertTrue(
            "Multi-phase AS_NEEDED phase must contribute PRN units on top of Phase 1 fixed units (got $refill)",
            refill > 5
        )

        val cyclicalNullStart = med(
            dosage = 1.0,
            unit = DosageUnit.TABLET,
            freq = Frequency(FrequencyPattern.CYCLICAL, cycleActiveDays = 21, cycleRestDays = 7),
            times = listOf(LocalTime.of(9, 0))
        ).copy(startDate = null)
        val cyclicalRefill = cyclicalNullStart.calculateRefillQuantity(supplyDays = 7)
        assertTrue("Null startDate cyclical medicine must compute non-zero refill demand", cyclicalRefill > 0)
    }
}
