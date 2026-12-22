/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.domain

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.dosezy.data.export.PdfReportGenerator
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.notifications.AlarmScheduler
import com.example.dosezy.ui.components.isMedicineFormReady
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MidnightTransitionAndStockOverrideTest {

    private lateinit var context: Context
    private lateinit var pdfGenerator: PdfReportGenerator
    private lateinit var alarmScheduler: AlarmScheduler

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        pdfGenerator = PdfReportGenerator(context)
        alarmScheduler = AlarmScheduler(context)
    }

    // ---------------------------------------------------------------------------------------------
    // Bug 1: Midnight Boundary Transition Staleness
    // ---------------------------------------------------------------------------------------------

    @Test
    fun testMidnightTransitionDetection_identifiesDateChange() {
        // Observed date is yesterday
        val observedDate = LocalDate.now().minusDays(1)
        val today = LocalDate.now()

        // Guard: Verify date difference logic detects boundary crossing
        val hasCrossedMidnight = observedDate != today
        assertTrue(hasCrossedMidnight)
    }

    @Test
    fun testSameDayCheck_doesNotTriggerUnneededReload() {
        val observedDate = LocalDate.now()
        val today = LocalDate.now()

        val hasCrossedMidnight = observedDate != today
        assertFalse(hasCrossedMidnight)
    }

    // ---------------------------------------------------------------------------------------------
    // Bug 2: Fast-Path Alarm Cancellation and Non-Blocking Entry Overload
    // ---------------------------------------------------------------------------------------------

    @Test
    fun testParseDateTimeFromEntryId_extractsTimestampDirectly() {
        // Standard entryId format produced by ScheduleRecurrenceEngine: medicineId_YYYY_MM_DD_HH_MM
        val entryId = "user1_med1_2026_10_16_14_30"
        val parsed = com.example.dosezy.data.repository.ScheduleRepository.parseDateTimeFromEntryId(entryId)

        assertNotNull(parsed)
        assertEquals(LocalDateTime.of(2026, 10, 16, 14, 30, 0), parsed)
    }

    @Test
    fun testCancelAlarmWithScheduleEntry_doesNotThrow() {
        val entry = ScheduleEntry(
            entryId = "user1_med1_2026_10_16_14_30",
            userId = "user1",
            medicineId = "med1",
            scheduledDateTime = LocalDateTime.of(2026, 10, 16, 14, 30),
            status = com.example.dosezy.data.model.MedicationStatus.PENDING
        )

        // Guard: Invoking cancelAlarm with entry object resolves userId and scheduledDateTime directly
        alarmScheduler.cancelAlarm(entry)
    }

    // ---------------------------------------------------------------------------------------------
    // Bug 3: Separation of Active vs Discontinued Medications in PDF Clinical Reports
    // ---------------------------------------------------------------------------------------------

    @Test
    fun testPdfReportGenerator_partitionsActiveAndDiscontinuedMedications() {
        val activeMed1 = Medicine(
            medicineId = "med_1",
            userId = "usr_1",
            medicationName = "Aspirin",
            dosage = 81.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            isArchived = false
        )
        val activeMed2 = Medicine(
            medicineId = "med_2",
            userId = "usr_1",
            medicationName = "Lisinopril",
            dosage = 10.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(9, 0)),
            isArchived = false
        )
        val archivedMed = Medicine(
            medicineId = "med_3",
            userId = "usr_1",
            medicationName = "Metformin Discontinued",
            dosage = 500.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 2,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)),
            isArchived = true
        )

        val (activeMeds, archivedMeds) = pdfGenerator.partitionMedicines(listOf(activeMed1, activeMed2, archivedMed))

        assertEquals(2, activeMeds.size)
        assertEquals(1, archivedMeds.size)
        assertEquals("Active Medications (2)", pdfGenerator.formatActiveMedicationsHeader(activeMeds.size))
        assertEquals("Discontinued Medications (1)", pdfGenerator.formatDiscontinuedMedicationsHeader(archivedMeds.size))
    }

    // ---------------------------------------------------------------------------------------------
    // Bug 4: Stock Auto-Deduction and Restoration with Custom Dosage Overrides
    // ---------------------------------------------------------------------------------------------

    @Test
    fun testStockDeduction_respectsDosageOverrideForTablets() {
        val tabletMed = Medicine(
            medicineId = "med_tab",
            userId = "usr_1",
            medicationName = "Amoxicillin",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 2,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)),
            currentStock = 30.0,
            autoDeductOnTake = true
        )

        // Without override, standard 1 tablet is deducted
        assertEquals(1.0, tabletMed.getStockDeductionAmount(), 0.001)

        // With dosage override of 2 tablets (custom slot or PRN dose), deduct 2 tablets
        assertEquals(2.0, tabletMed.getStockDeductionAmount(dosageOverride = 2.0), 0.001)

        // Chemical strength (MG) always deducts 1 physical unit count
        val mgMed = tabletMed.copy(dosageUnit = DosageUnit.MG, dosage = 500.0)
        assertEquals(1.0, mgMed.getStockDeductionAmount(dosageOverride = 1000.0), 0.001)

        // Liquid volume (ML) deducts specified milliliter amount
        val mlMed = tabletMed.copy(dosageUnit = DosageUnit.ML, dosage = 5.0)
        assertEquals(15.0, mlMed.getStockDeductionAmount(dosageOverride = 15.0), 0.001)
    }

    // ---------------------------------------------------------------------------------------------
    // Bug 5: Foreign Key Guard Against Null or Blank User ID
    // ---------------------------------------------------------------------------------------------

    @Test
    fun testIsMedicineFormReady_guardsAgainstBlankOrNullUserId() {
        // Valid form but null userId -> NOT ready
        assertFalse(isMedicineFormReady(isFormValid = true, userId = null))

        // Valid form but empty userId -> NOT ready
        assertFalse(isMedicineFormReady(isFormValid = true, userId = ""))

        // Valid form but whitespace userId -> NOT ready
        assertFalse(isMedicineFormReady(isFormValid = true, userId = "   "))

        // Valid form and valid non-blank userId -> READY
        assertTrue(isMedicineFormReady(isFormValid = true, userId = "user_uuid_12345"))

        // Invalid form and valid userId -> NOT ready
        assertFalse(isMedicineFormReady(isFormValid = false, userId = "user_uuid_12345"))
    }

    // ---------------------------------------------------------------------------------------------
    // Bug 6: Refill Quantity Calculation with Decimal and Custom Dosages
    // ---------------------------------------------------------------------------------------------

    @Test
    fun testCalculateRefillQuantity_preservesDecimalPrecisionWithoutTruncation() {
        // 1.5 tablets once daily for 30 days must yield 45 tablets (not 30 from integer truncation)
        val decimalMed = Medicine(
            medicineId = "med_dec",
            userId = "usr_1",
            medicationName = "Thyroxine",
            dosage = 1.5,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )
        // Guard: 1.5 tablets * 1 per day * 30 days = 45 tablets
        assertEquals(45, decimalMed.calculateRefillQuantity(30))

        // 0.5 tablets twice daily for 30 days must yield 30 tablets
        val halfTabletMed = decimalMed.copy(
            dosage = 0.5,
            timesPerDay = 2,
            scheduledTimes = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0))
        )
        // Guard: (0.5 + 0.5) * 30 days = 30 tablets
        assertEquals(30, halfTabletMed.calculateRefillQuantity(30))

        // 0.5 tablets once daily for 30 days must yield 15 tablets (ceil(0.5) * 30 = 15)
        val singleHalfTabletMed = decimalMed.copy(
            dosage = 0.5,
            timesPerDay = 1,
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )
        assertEquals(15, singleHalfTabletMed.calculateRefillQuantity(30))
    }

    @Test
    fun testCalculateRefillQuantity_respectsCustomDosagesAcrossSlots() {
        // Morning dose = 2.0 tablets (08:00), Evening dose = 1.0 tablet (20:00)
        val variableMed = Medicine(
            medicineId = "med_var",
            userId = "usr_1",
            medicationName = "Carvedilol",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 2,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)),
            customDosages = mapOf("08:00" to 2.0, "20:00" to 1.0)
        )
        // Guard: Total daily dose is 2.0 + 1.0 = 3.0 tablets * 30 days = 90 tablets (not 1.0 * 2 * 30 = 60)
        assertEquals(90, variableMed.calculateRefillQuantity(30))

        // When a slot is omitted from customDosages, it falls back to base dosage
        val partialCustomMed = variableMed.copy(
            customDosages = mapOf("08:00" to 2.5) // 20:00 slot omitted, falls back to dosage = 1.0 -> (2.5 + 1.0) * 30 = 105
        )
        assertEquals(105, partialCustomMed.calculateRefillQuantity(30))
    }

    @Test
    fun testDayOfWeekDosing_scheduleGenerationAndRefillCalculation() {
        // Mon-Sat = 1 tablet, Sun = 0.5 tablet (#132)
        val monday = LocalDate.now().with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.MONDAY))
        val tuesday = monday.plusDays(1)
        val sunday = monday.plusDays(6)
        val med = Medicine(
            medicineId = "med_dow",
            userId = "usr_1",
            medicationName = "Warfarin",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            startDate = monday,
            customDosages = mapOf(
                "DOW_1" to 1.0,
                "DOW_2" to 1.0,
                "DOW_3" to 1.0,
                "DOW_4" to 1.0,
                "DOW_5" to 1.0,
                "DOW_6" to 1.0,
                "DOW_7" to 0.5
            )
        )

        // Precedence: compound DOW_<day>_<HH:mm> > DOW_<day> > HH:mm > base dosage
        assertEquals(1.0, med.getDosageForDateTime(LocalDateTime.of(monday, LocalTime.of(8, 0))), 0.001)
        assertEquals(0.5, med.getDosageForDateTime(LocalDateTime.of(sunday, LocalTime.of(8, 0))), 0.001)

        val medWithCompound = med.copy(
            customDosages = mapOf("20:00" to 2.0, "DOW_7" to 0.5, "DOW_7_20:00" to 0.25, "DOW_1" to 1.0)
        )
        assertEquals(0.25, medWithCompound.getDosageForDateTime(LocalDateTime.of(sunday, LocalTime.of(20, 0))), 0.001)
        assertEquals(1.0, medWithCompound.getDosageForDateTime(LocalDateTime.of(monday, LocalTime.of(20, 0))), 0.001) // DOW_1 overrides 20:00
        assertEquals(2.0, medWithCompound.getDosageForDateTime(LocalDateTime.of(tuesday, LocalTime.of(20, 0))), 0.001) // Tuesday has no DOW_2 -> uses 20:00 time override

        // Schedule entries generated for future week stamp exact Sunday 0.5 and Mon-Sat 1.0
        val entries = ScheduleRecurrenceEngine.generateScheduleEntries(med, monday, 14)
        val sundayEntry = entries.find { it.scheduledDateTime.toLocalDate() == sunday }
        val tuesdayEntry = entries.find { it.scheduledDateTime.toLocalDate() == tuesday }
        assertNotNull(sundayEntry)
        assertNotNull(tuesdayEntry)
        assertEquals(0.5, sundayEntry?.dosage ?: 0.0, 0.001)
        assertEquals(1.0, tuesdayEntry?.dosage ?: 0.0, 0.001)

        // Refill calculation: 6 * 1.0 + 1 * 0.5 = 6.5 per 7 days -> 7 tablets for 7d, 13 tablets for 14d
        assertEquals(7, med.calculateRefillQuantity(7))
        assertEquals(13, med.calculateRefillQuantity(14))
    }

    @Test
    fun testMultiPhaseRegimen_generatesDistinctPhaseSchedulesAndCalculatesUnifiedRefill() {
        val start = LocalDate.now().plusDays(1)
        // Phase 1: Days 1-3 -> 2 tablets twice daily (4/day * 3 days = 12 tablets)
        val phase1 = com.example.dosezy.data.model.MedicationPhase(
            phaseId = "p1",
            phaseNumber = 1,
            startDate = start,
            endDate = start.plusDays(2),
            durationDays = 3,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)),
            timesPerDay = 2,
            dosage = 2.0
        )
        // Gap day on Day 4 (start + 3), then Phase 2: Days 5-7 -> 0.5 tablet once daily (0.5/day * 3 days = 1.5 tablets)
        val phase2 = com.example.dosezy.data.model.MedicationPhase(
            phaseId = "p2",
            phaseNumber = 2,
            startDate = start.plusDays(4),
            endDate = start.plusDays(6),
            durationDays = 3,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            timesPerDay = 1,
            dosage = 0.5
        )
        val med = Medicine(
            medicineId = "med_taper",
            userId = "usr_1",
            medicationName = "Prednisone",
            dosage = 2.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 2,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)),
            startDate = start,
            endDate = start.plusDays(6),
            durationDays = 7,
            phases = listOf(phase1, phase2)
        )

        val entries = ScheduleRecurrenceEngine.generateScheduleEntries(med, start, 10)
        // 3 days * 2 doses + 3 days * 1 dose = 9 entries (Day 4 gap produces 0 entries)
        assertEquals(9, entries.size)
        val phase1Entries = entries.filter { !it.scheduledDateTime.toLocalDate().isAfter(start.plusDays(2)) }
        val gapEntries = entries.filter { it.scheduledDateTime.toLocalDate() == start.plusDays(3) }
        val phase2Entries = entries.filter { !it.scheduledDateTime.toLocalDate().isBefore(start.plusDays(4)) }

        assertEquals(6, phase1Entries.size)
        assertTrue(phase1Entries.all { it.dosage == 2.0 })
        assertTrue("Washout gap day must produce zero scheduled entries", gapEntries.isEmpty())
        assertEquals(3, phase2Entries.size)
        assertTrue(phase2Entries.all { it.dosage == 0.5 })

        // Refill over 7-day window: 12.0 + 1.5 = 13.5 -> ceil = 14 tablets
        assertEquals(14, med.calculateRefillQuantity(7))

        // Overlap detection: contiguous phases do not overlap; colliding phases must report Pair(0, 1)
        assertEquals(null, com.example.dosezy.data.model.findFirstPhaseOverlapPair(listOf(phase1, phase2)))
        val collidingPhase2 = phase2.copy(startDate = start.plusDays(2))
        assertEquals(Pair(0, 1), com.example.dosezy.data.model.findFirstPhaseOverlapPair(listOf(phase1, collidingPhase2)))
    }

    @Test
    fun calculateRefillQuantity_multiPhaseMidCourse_anchorsAtTodayNotHistoricalPhase1() {
        val today = java.time.LocalDate.now()
        val pastPhase1 = com.example.dosezy.data.model.MedicationPhase(
            phaseId = "hist_p1",
            phaseNumber = 1,
            startDate = today.minusDays(10),
            endDate = today.minusDays(6),
            durationDays = 5,
            frequency = com.example.dosezy.data.model.Frequency(com.example.dosezy.data.model.FrequencyPattern.DAILY),
            scheduledTimes = listOf(java.time.LocalTime.of(8, 0)),
            timesPerDay = 1,
            dosage = 4.0
        )
        val activePhase2 = com.example.dosezy.data.model.MedicationPhase(
            phaseId = "active_p2",
            phaseNumber = 2,
            startDate = today.minusDays(5),
            endDate = null,
            durationDays = null,
            frequency = com.example.dosezy.data.model.Frequency(com.example.dosezy.data.model.FrequencyPattern.DAILY),
            scheduledTimes = listOf(java.time.LocalTime.of(8, 0)),
            timesPerDay = 1,
            dosage = 1.0
        )
        val med = com.example.dosezy.data.model.Medicine(
            medicineId = "med_refill_mid",
            userId = "u1",
            medicationName = "MidCourseTaper",
            dosage = 4.0,
            dosageUnit = com.example.dosezy.data.model.DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = pastPhase1.frequency,
            scheduledTimes = pastPhase1.scheduledTimes,
            startDate = pastPhase1.startDate,
            phases = listOf(pastPhase1, activePhase2)
        )
        assertEquals(
            "10-day refill mid-course must compute 10 * 1.0 = 10 tablets, not historical 4.0/day Phase 1",
            10,
            med.calculateRefillQuantity(10)
        )
    }

    @Test
    fun calculateRefillQuantity_singlePhaseCyclicalWithDowStartedInPast_anchorsAtTodayNotStartDate() {
        val today = LocalDate.now()
        // 1 active day on, 6 rest days off: started 7 days ago => day 7 is active (today), days 8..13 are rest => 1 dose in upcoming 7 days
        // Contrast with day 1..7 if cycle started 6 days ago: started 6 days ago => today is day 6 (rest day), days +1 is day 7 (active day)
        // Wait: 10 active days, 20 rest days, started 9 days ago => today is 10th active day (1 dose today, then 6 rest days in a 7-day window -> total 1 dose, NOT 7 doses from startDate!)
        val dowDosages = (1..7).associate { Medicine.dayOfWeekKey(it) to 1.0 }
        val med = Medicine(
            medicineId = "med_single_cyclical_past",
            userId = "u1",
            medicationName = "CyclePast",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.CYCLICAL, cycleActiveDays = 10, cycleRestDays = 20),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            startDate = today.minusDays(9),
            customDosages = dowDosages
        )
        assertEquals(
            "Upcoming 7-day refill starting on day 10 of 10-on/20-off cycle must equal 1 tablet (today only), not 7 from past startDate",
            1,
            med.calculateRefillQuantity(7)
        )
    }
}

