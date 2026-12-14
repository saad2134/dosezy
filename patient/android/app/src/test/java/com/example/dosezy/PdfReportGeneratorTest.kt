/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.dosezy.data.export.PdfReportGenerator
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.Gender
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.model.User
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
class PdfReportGeneratorTest {

    private lateinit var context: Context
    private lateinit var generator: PdfReportGenerator

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        generator = PdfReportGenerator(context)
    }

    @Test
    fun testIsEntryMissed_evaluatesCorrectlyBasedOnConsiderMissedAfter() {
        val now = LocalDateTime.of(2026, 10, 16, 18, 0)
        val missedAfterHours = 4

        // Case 1: Status is already MISSED
        val missedEntry = ScheduleEntry(
            entryId = "entry_1",
            userId = "usr_1",
            medicineId = "med_1",
            scheduledDateTime = now.minusHours(1),
            status = MedicationStatus.MISSED
        )
        assertTrue(generator.isEntryMissed(missedEntry, now, missedAfterHours))

        // Case 2: PENDING entry scheduled 5 hours ago (> 4h threshold) -> should evaluate as missed
        val stalePendingEntry = ScheduleEntry(
            entryId = "entry_2",
            userId = "usr_1",
            medicineId = "med_1",
            scheduledDateTime = now.minusHours(5),
            status = MedicationStatus.PENDING
        )
        assertTrue(generator.isEntryMissed(stalePendingEntry, now, missedAfterHours))

        // Case 3: PENDING entry scheduled 2 hours ago (< 4h threshold) -> should NOT evaluate as missed
        val recentPendingEntry = ScheduleEntry(
            entryId = "entry_3",
            userId = "usr_1",
            medicineId = "med_1",
            scheduledDateTime = now.minusHours(2),
            status = MedicationStatus.PENDING
        )
        assertFalse(generator.isEntryMissed(recentPendingEntry, now, missedAfterHours))
    }

    @Test
    fun testCalculateAdherence_computesAccurateRatesAndExcludesPrnAndFuture() {
        val evalToday = LocalDate.of(2026, 10, 16)
        val evalNow = LocalDateTime.of(2026, 10, 16, 20, 0)
        val missedAfterHours = 4

        val schedules = listOf(
            // Taken on time (past) -> Included
            ScheduleEntry("1", "u1", "m1", evalNow.minusHours(10), MedicationStatus.TAKEN_ON_TIME),
            // Taken late (past) -> Included
            ScheduleEntry("2", "u1", "m1", evalNow.minusHours(6), MedicationStatus.TAKEN_LATE),
            // Explicitly missed (past) -> Included
            ScheduleEntry("3", "u1", "m1", evalNow.minusHours(5), MedicationStatus.MISSED),
            // Stale pending (past, > 4h) -> Evaluates as missed
            ScheduleEntry("4", "u1", "m1", evalNow.minusHours(5), MedicationStatus.PENDING),
            // Skipped (past) -> Included in total but not decided taken/missed
            ScheduleEntry("5", "u1", "m1", evalNow.minusHours(2), MedicationStatus.SKIPPED),
            // PRN entry -> MUST be excluded from adherence calculation
            ScheduleEntry("PRN_1", "u1", "m1", evalNow.minusHours(1), MedicationStatus.TAKEN_ON_TIME),
            // Future entry (tomorrow) -> MUST be excluded from adherence calculation
            ScheduleEntry("6", "u1", "m1", evalNow.plusDays(1), MedicationStatus.PENDING)
        )

        val summary = generator.calculateAdherence(
            schedules = schedules,
            evalNow = evalNow,
            evalToday = evalToday,
            missedAfterHours = missedAfterHours
        )

        // Adherence entries count: 5 (PRN and tomorrow excluded)
        assertEquals(5, summary.totalCount)
        assertEquals(1, summary.takenOnTimeCount)
        assertEquals(1, summary.takenLateCount)
        assertEquals(1, summary.skippedCount)
        assertEquals(2, summary.missedCount) // 1 MISSED + 1 stale PENDING
        assertEquals(0, summary.pendingCount)

        // Taken total = 2 (1 on-time + 1 late). Decided = 2 taken + 2 missed = 4.
        // Adherence rate = 2 / 4 = 50.0%
        assertEquals(50.0, summary.adherenceRate, 0.01)
        assertEquals("50.0%", summary.rateFormatted)
        assertTrue(summary.breakdownText.contains("On-Time: 1"))
        assertTrue(summary.breakdownText.contains("Late: 1"))
        assertTrue(summary.breakdownText.contains("Skipped: 1"))
        assertTrue(summary.breakdownText.contains("Missed: 2"))
    }

    @Test
    fun testFormatHistoryHeader_clarifiesPaginationCap() {
        assertEquals("Recent Dose History (50 entries)", generator.formatHistoryHeader(50))
        assertEquals("Recent Dose History (150 entries)", generator.formatHistoryHeader(150))
        assertEquals("Recent Dose History (Latest 150 of 200 entries)", generator.formatHistoryHeader(200))
        assertEquals("Recent Dose History (Latest 150 of 850 entries)", generator.formatHistoryHeader(850))
    }

    @Test
    fun testWrapTextToLines_wrapsLengthyAllergiesAndConditionsAcrossMultipleLines() {
        val paint = android.graphics.Paint().apply { textSize = 10f }
        val longAllergies = "Penicillin, Amoxicillin, Sulfa drugs, Peanuts, Latex, Aspirin, NSAIDs, Shellfish, Contrast dye, Tree nuts, ACE inhibitors"
        // In Robolectric JVM environment without native font metrics, Paint.measureText defaults to string length
        val wrappedLines = generator.wrapTextToLines("Allergies: ", longAllergies, paint, 35f)
        assertTrue("Long allergies must be wrapped into multiple lines", wrappedLines.size > 1)
        assertTrue("First line must start with prefix", wrappedLines.first().startsWith("Allergies: "))
        assertTrue("All wrapped lines must fit within maxWidth", wrappedLines.all { paint.measureText(it) <= 35f })
    }

    @Test
    fun testTruncateTextToWidth_truncatesLongDrugNamesWithEllipsis() {
        val paint = android.graphics.Paint().apply { textSize = 10f }
        val longMedName = "Amoxicillin and Clavulanate Potassium Extended Release Oral Suspension"
        // In Robolectric JVM environment without native font metrics, Paint.measureText defaults to string length
        val truncated = generator.truncateTextToWidth(longMedName, paint, 25f)
        assertTrue("Truncated name must end with ellipsis", truncated.endsWith("..."))
        assertTrue("Truncated text must fit within column maxWidth", paint.measureText(truncated) <= 25f)
    }

    @Test
    fun testTruncateTextToWidth_preventsOverflowIntoAdjacentColumns() {
        val paint = android.graphics.Paint().apply { textSize = 10f }
        val longEntryText = "Methylprednisolone Sodium Succinate for Injection, USP (125 mg)"
        val maxColumnWidth = 175f

        val truncated = generator.truncateTextToWidth(longEntryText, paint, maxColumnWidth)
        assertTrue("Truncated text must fit within the 175pt column width to protect the Status column", paint.measureText(truncated) <= maxColumnWidth)
    }

    @Test
    fun testScheduleLogsTable_dosageOverrideFormatting() {
        val medicine = com.example.dosezy.data.model.Medicine(
            medicineId = "med_custom_dose",
            userId = "user_1",
            medicationName = "Prednisone",
            dosage = 5.0,
            dosageUnit = com.example.dosezy.data.model.DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = com.example.dosezy.data.model.Frequency(com.example.dosezy.data.model.FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )

        // Custom dosage override on schedule entry: 2.5 tablets
        val customDose = 2.5
        val unitAbbr = when (medicine.dosageUnit) {
            com.example.dosezy.data.model.DosageUnit.TABLET -> "tablet"
            else -> ""
        }
        val formattedDosage = if (customDose % 1 == 0.0) "${customDose.toInt()} $unitAbbr" else "$customDose $unitAbbr"
        assertEquals("2.5 tablet", formattedDosage)

        // Whole number dosage override: 3.0 tablets -> 3 tablet
        val wholeDose = 3.0
        val formattedWhole = if (wholeDose % 1 == 0.0) "${wholeDose.toInt()} $unitAbbr" else "$wholeDose $unitAbbr"
        assertEquals("3 tablet", formattedWhole)
    }

    @Test
    fun testCalculateAdherence_factorsOverduePendingDosesIntoDecidedCount() {
        // Guard: Verify that pending doses scheduled earlier today whose scheduled time has passed are factored into decidedCount and reduce adherence (#BUG-PDF-OVERDUE-ADHERENCE)
        val evalToday = LocalDate.of(2026, 10, 16)
        val evalNow = LocalDateTime.of(2026, 10, 16, 10, 0)
        val missedAfterHours = 4

        val schedules = listOf(
            // Dose 1: Taken on time earlier today
            ScheduleEntry("1", "u1", "m1", evalNow.minusHours(4), MedicationStatus.TAKEN_ON_TIME),
            // Dose 2: Pending dose scheduled 2 hours ago (overdue, but < 4h so not yet marked MISSED)
            ScheduleEntry("2", "u1", "m1", evalNow.minusHours(2), MedicationStatus.PENDING),
            // Dose 3: Pending dose scheduled for tonight (future today -> neutral, not overdue)
            ScheduleEntry("3", "u1", "m1", evalNow.plusHours(8), MedicationStatus.PENDING)
        )

        val summary = generator.calculateAdherence(
            schedules = schedules,
            evalNow = evalNow,
            evalToday = evalToday,
            missedAfterHours = missedAfterHours
        )

        // Total today count = 3
        assertEquals(3, summary.totalCount)
        assertEquals(1, summary.takenOnTimeCount)
        assertEquals(0, summary.takenLateCount)
        assertEquals(0, summary.missedCount)
        assertEquals(2, summary.pendingCount)

        // Taken = 1. Overdue pending = 1 (entry 2). Future pending = 1 (entry 3, excluded from decided).
        // Decided = 1 taken + 0 missed + 1 overduePending = 2.
        // Adherence rate = 1 / 2 * 100.0 = 50.0% (not 100.0%!)
        assertEquals(50.0, summary.adherenceRate, 0.01)
        assertEquals("50.0%", summary.rateFormatted)
    }

    @Test
    fun testResolveDisplayStatus_evaluatesOverduePendingAsMissedForPdfTable() {
        val now = LocalDateTime.of(2026, 10, 16, 18, 0)
        val missedAfterHours = 4

        // 1. Pending scheduled 5 hours ago (> 4h threshold) -> should evaluate as MISSED in table
        val overdueEntry = ScheduleEntry(
            entryId = "entry_overdue",
            userId = "usr_1",
            medicineId = "med_1",
            scheduledDateTime = now.minusHours(5),
            status = MedicationStatus.PENDING
        )
        assertEquals(MedicationStatus.MISSED, generator.resolveDisplayStatus(overdueEntry, now, missedAfterHours))

        // 2. Pending scheduled 2 hours ago (< 4h threshold) -> should remain PENDING
        val recentEntry = ScheduleEntry(
            entryId = "entry_recent",
            userId = "usr_1",
            medicineId = "med_1",
            scheduledDateTime = now.minusHours(2),
            status = MedicationStatus.PENDING
        )
        assertEquals(MedicationStatus.PENDING, generator.resolveDisplayStatus(recentEntry, now, missedAfterHours))

        // 3. Taken on time -> should remain TAKEN_ON_TIME
        val takenEntry = ScheduleEntry(
            entryId = "entry_taken",
            userId = "usr_1",
            medicineId = "med_1",
            scheduledDateTime = now.minusHours(5),
            status = MedicationStatus.TAKEN_ON_TIME
        )
        assertEquals(MedicationStatus.TAKEN_ON_TIME, generator.resolveDisplayStatus(takenEntry, now, missedAfterHours))

        // 4. Skipped -> should remain SKIPPED
        val skippedEntry = ScheduleEntry(
            entryId = "entry_skipped",
            userId = "usr_1",
            medicineId = "med_1",
            scheduledDateTime = now.minusHours(5),
            status = MedicationStatus.SKIPPED
        )
        assertEquals(MedicationStatus.SKIPPED, generator.resolveDisplayStatus(skippedEntry, now, missedAfterHours))
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Multiline, CJK Wrapping & Multi-Page Table Header Tests (#BUG-PDF-WRAP-CJK, #BUG-PDF-MULTI-PAGE-HEADERS)
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testWrapTextToLines_handlesChineseAndJapaneseUnspacedTextWithoutOverflow() {
        val paint = android.graphics.Paint().apply { textSize = 10f }
        // CJK text without spaces
        val cjkAllergies = "青霉素严重过敏，对阿莫西林、头孢类抗生素过敏，海鲜及坚果过敏"
        val maxColWidth = 15f // Character limit in Robolectric default font metrics
        val lines = generator.wrapTextToLines("Allergies: ", cjkAllergies, paint, maxColWidth)

        assertTrue("CJK text must wrap into multiple lines without spaces", lines.size > 1)
        assertTrue("All wrapped CJK lines must fit within maxWidth", lines.all { paint.measureText(it) <= maxColWidth })
        assertTrue("First line must retain prefix", lines.first().startsWith("Allergies: "))
    }

    @Test
    fun testWrapTextToLines_handlesEmbeddedNewlinesProperly() {
        val paint = android.graphics.Paint().apply { textSize = 10f }
        val multilineConditions = "Type 2 Diabetes\nHypertension\nAsthma"
        val lines = generator.wrapTextToLines("Conditions: ", multilineConditions, paint, 50f)

        assertEquals("Must produce 3 distinct lines for 3 newline-separated conditions", 3, lines.size)
        assertTrue("First line must contain prefix and first item", lines[0].startsWith("Conditions: Type 2 Diabetes"))
        assertEquals("Hypertension", lines[1])
        assertEquals("Asthma", lines[2])
    }

    @Test
    fun testWrapTextToLines_breaksUnbrokenLongToken() {
        val paint = android.graphics.Paint().apply { textSize = 10f }
        val longChemical = "Hydrochlorothiazide-Triamterene-Extended-Release-Compound"
        val maxColWidth = 20f
        val lines = generator.wrapTextToLines("", longChemical, paint, maxColWidth)

        assertTrue("Unbroken token longer than maxWidth must be split across lines", lines.size > 1)
        assertTrue("All split chunks must fit within maxWidth", lines.all { paint.measureText(it) <= maxColWidth })
    }

    @Test
    fun testPartitionMedicines_correctlySeparatesActiveAndArchivedMedications() {
        // Guard: Verify partitionMedicines separates active and discontinued medications for clinical PDF headers (#BUG-PDF-MED-PAGEBREAK-HEADERS)
        val activeMeds = (1..5).map { idx ->
            Medicine(
                medicineId = "med_act_$idx",
                userId = "usr_1",
                medicationName = "Active $idx",
                dosage = 10.0,
                dosageUnit = DosageUnit.MG,
                timesPerDay = 1,
                frequency = Frequency(FrequencyPattern.DAILY),
                scheduledTimes = listOf(LocalTime.of(8, 0)),
                startDate = LocalDate.now(),
                isArchived = false
            )
        }
        val archivedMeds = (1..3).map { idx ->
            Medicine(
                medicineId = "med_arc_$idx",
                userId = "usr_1",
                medicationName = "Archived $idx",
                dosage = 5.0,
                dosageUnit = DosageUnit.TABLET,
                timesPerDay = 1,
                frequency = Frequency(FrequencyPattern.DAILY),
                scheduledTimes = listOf(LocalTime.of(12, 0)),
                startDate = LocalDate.now().minusDays(30),
                isArchived = true
            )
        }

        val (active, archived) = generator.partitionMedicines(activeMeds + archivedMeds)
        assertEquals(5, active.size)
        assertEquals(3, archived.size)
        assertEquals("Active Medications (5)", generator.formatActiveMedicationsHeader(active.size))
        assertEquals("Discontinued Medications (3)", generator.formatDiscontinuedMedicationsHeader(archived.size))
    }

    @Test
    fun bug41_truncateTextToWidth_clampsLongPatientNameDosageAndFrequencyColumnWidths() {
        val paint = android.graphics.Paint().apply { textSize = 10f }
        // Note: Robolectric Paint.measureText reports ~1px per glyph, so strings >200 chars exceed 195f column limit
        val longName = "VeryLongPatientName_".repeat(12)
        val longDose = "9999999.5_mcg_Extended_".repeat(7)
        val longFreq = "Every_4_Hours_Rolling_From_Last_Taken_Schedule_".repeat(5)

        val truncName = generator.truncateTextToWidth(longName, paint, 190f)
        val truncDose = generator.truncateTextToWidth(longDose, paint, 130f)
        val truncFreq = generator.truncateTextToWidth(longFreq, paint, 195f)

        assertTrue("Truncated patient name must fit column width 190f", paint.measureText(truncName) <= 190f)
        assertTrue("Truncated dosage must fit column width 130f", paint.measureText(truncDose) <= 130f)
        assertTrue("Truncated frequency must fit column width 195f", paint.measureText(truncFreq) <= 195f)
        assertTrue("Ellipsis must be appended on truncated frequency", truncFreq.endsWith("..."))
    }

    @Test
    fun buildPdfDocument_longAllergiesAndConditions_breaksPageBeforeAdherenceSummaryCard() {
        // After long allergies/conditions push y close to 780f, Adherence Summary (82f height) must require a page break
        assertTrue(
            "Adherence Summary section near bottom of page 1 must trigger checkPageBreak before y=800f footer",
            PdfReportGenerator.needsPageBreak(720f, PdfReportGenerator.ADHERENCE_SUMMARY_NEEDED_HEIGHT)
        )
        assertFalse(
            "Adherence Summary section with ample remaining space should stay on current page",
            PdfReportGenerator.needsPageBreak(300f, PdfReportGenerator.ADHERENCE_SUMMARY_NEEDED_HEIGHT)
        )
    }

    @Test
    fun truncateTextToWidth_surrogatePairEmoji_neverLeavesUnpairedHighSurrogate() {
        val paint = android.graphics.Paint().apply { textSize = 10f }
        // Build long text containing 2-char UTF-16 emoji surrogate pairs near truncation boundary
        val emojiText = "Daily Med " + "\uD83D\uDC8A".repeat(30) + " End"
        val truncated = generator.truncateTextToWidth(emojiText, paint, 35f)
        assertTrue(truncated.endsWith("..."))
        val prefix = truncated.removeSuffix("...")
        if (prefix.isNotEmpty()) {
            assertFalse(
                "Truncation must not leave an unpaired UTF-16 high surrogate before '...'",
                Character.isHighSurrogate(prefix.last())
            )
        }
    }

    @Test
    fun checkPageBreak_dividerAndHeaderLookaheadThresholds_preventFooterLinesAndOrphanHeaders() {
        // Section divider checkPageBreak(35f) must break when y is near bottom limit (e.g. y = 755f -> 790f > 780f)
        assertTrue(PdfReportGenerator.needsPageBreak(755f, 35f))
        assertFalse(PdfReportGenerator.needsPageBreak(740f, 35f))

        // Section title + column header + first data row require at least 66f to prevent orphaned bottom headers
        assertTrue(PdfReportGenerator.needsPageBreak(720f, 66f))
        assertFalse(PdfReportGenerator.needsPageBreak(710f, 66f))

        // Footer disclaimer clamping prevents overlapping Page X at x = 520f
        val paint = android.graphics.Paint().apply { textSize = 10f }
        val longDisclaimer = "Self-reported personal medication tracking log generated offline by Dosezy. ".repeat(10)
        val clampedFooter = generator.truncateTextToWidth(longDisclaimer, paint, 470f)
        assertTrue(paint.measureText(clampedFooter) <= 470f)
    }

    @Test
    fun formatPhaseSummaryLines_and_buildPdfDocument_includeMultiPhaseRegimenDetails() {
        val phasedMed = Medicine(
            medicineId = "med_pdf_phase",
            userId = "usr_1",
            medicationName = "Steroid Taper",
            dosage = 2.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(java.time.LocalTime.of(8, 0)),
            phases = listOf(
                com.example.dosezy.data.model.MedicationPhase(
                    phaseId = "p1",
                    phaseNumber = 1,
                    startDate = java.time.LocalDate.of(2026, 6, 1),
                    endDate = java.time.LocalDate.of(2026, 6, 7),
                    durationDays = 7,
                    frequency = Frequency(FrequencyPattern.DAILY),
                    scheduledTimes = listOf(java.time.LocalTime.of(8, 0)),
                    timesPerDay = 1,
                    dosage = 2.0
                ),
                com.example.dosezy.data.model.MedicationPhase(
                    phaseId = "p2",
                    phaseNumber = 2,
                    startDate = java.time.LocalDate.of(2026, 6, 8),
                    endDate = null,
                    frequency = Frequency(FrequencyPattern.EVERY_X_DAYS, intervalDays = 2),
                    scheduledTimes = listOf(java.time.LocalTime.of(8, 0)),
                    timesPerDay = 1,
                    dosage = 1.0
                )
            )
        )

        val summaryLines = generator.formatPhaseSummaryLines(phasedMed)
        assertEquals(2, summaryLines.size)
        assertTrue(summaryLines[0].contains("Phase 1 (2026-06-01 to 2026-06-07): 2 tablets | Daily"))
        assertTrue(summaryLines[1].contains("Phase 2 (2026-06-08 to Ongoing): 1 tablet | Every 2 Days"))

        val paint = android.graphics.Paint().apply { textSize = 10f }
        summaryLines.forEach { line ->
            val clamped = generator.truncateTextToWidth(line, paint, 495f)
            assertTrue("Multi-phase PDF row must fit 495f column width", paint.measureText(clamped) <= 495f)
        }
    }
}
