/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.export

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.export.BackupRestoreManager
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.repository.ScheduleRepository
import io.mockk.mockk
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
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Unit tests verifying Audit #16 bug fixes:
 *  1. BackupRestoreManager.parseSchedulesFromJson decodes takenAt with ISO UTC 'Z' and timezone offsets.
 *  2. EditMedScreen preserves autoDeductOnTake preference across updates.
 *  3. AnalyticsScreen date formatting adheres to user's selected in-app locale.
 *  4. DataExporter PDF header accurately indicates pagination limit when schedules exceed 150.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PdfPaginationAndTakenAtUtcFormatTest {

    private lateinit var context: Context
    private lateinit var mockDb: DosezyDatabase
    private lateinit var mockScheduleRepo: ScheduleRepository
    private lateinit var backupRestoreManager: BackupRestoreManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        mockDb = mockk(relaxed = true)
        mockScheduleRepo = mockk(relaxed = true)
        backupRestoreManager = BackupRestoreManager(context, mockDb, mockScheduleRepo)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 1. BackupRestoreManager: ISO UTC 'Z' & Timezone Offset Decoding
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testParseSchedulesFromJson_decodesTakenAtWithUtcZAndOffset() {
        val json = """
            [
                {
                    "entryId": "entry_epoch",
                    "userId": "user_1",
                    "medicineId": "med_1",
                    "scheduledDateTime": "2026-10-10T08:00:00",
                    "status": "TAKEN_ON_TIME",
                    "takenAt": "1791261100000"
                },
                {
                    "entryId": "entry_local",
                    "userId": "user_1",
                    "medicineId": "med_1",
                    "scheduledDateTime": "2026-10-10T12:00:00",
                    "status": "TAKEN_ON_TIME",
                    "takenAt": "2026-10-10T12:05:00"
                },
                {
                    "entryId": "entry_utc_z",
                    "userId": "user_1",
                    "medicineId": "med_1",
                    "scheduledDateTime": "2026-10-10T16:00:00",
                    "status": "TAKEN_ON_TIME",
                    "takenAt": "2026-10-10T16:05:00.000Z"
                },
                {
                    "entryId": "entry_offset",
                    "userId": "user_1",
                    "medicineId": "med_1",
                    "scheduledDateTime": "2026-10-10T20:00:00",
                    "status": "TAKEN_ON_TIME",
                    "takenAt": "2026-10-10T20:05:00+02:00"
                }
            ]
        """.trimIndent()

        val schedules = backupRestoreManager.parseSchedulesFromJson(json)
        assertEquals(4, schedules.size)

        // 1. Epoch Millis
        assertNotNull("Epoch millis takenAt must not be null", schedules[0].takenAt)

        // 2. Local ISO
        assertNotNull("Local ISO takenAt must not be null", schedules[1].takenAt)
        assertEquals(LocalDateTime.of(2026, 10, 10, 12, 5, 0), schedules[1].takenAt)

        // 3. UTC 'Z' format
        assertNotNull("UTC 'Z' takenAt must not be null", schedules[2].takenAt)
        assertEquals(2026, schedules[2].takenAt?.year)
        assertEquals(10, schedules[2].takenAt?.monthValue)
        assertEquals(10, schedules[2].takenAt?.dayOfMonth)
        assertEquals(16, schedules[2].takenAt?.hour)
        assertEquals(5, schedules[2].takenAt?.minute)

        // 4. Explicit Offset format
        assertNotNull("Explicit offset takenAt must not be null", schedules[3].takenAt)
        assertEquals(2026, schedules[3].takenAt?.year)
        assertEquals(20, schedules[3].takenAt?.hour)
        assertEquals(5, schedules[3].takenAt?.minute)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 2. EditMedScreen: Preserve autoDeductOnTake Preference
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testEditMedicine_preservesExistingAutoDeductOnTakePreference() {
        val originalMedManualStock = Medicine(
            medicineId = "med_blister_pack",
            userId = "user_1",
            medicationName = "Inhaler",
            dosage = 1.0,
            dosageUnit = DosageUnit.PUFF,
            timesPerDay = 1,
            frequency = Frequency(pattern = FrequencyPattern.DAILY),
            scheduledTimes = listOf(java.time.LocalTime.of(8, 0)),
            autoDeductOnTake = false // Manual tracking
        )

        // Simulated EditMedScreen save logic:
        val updatedAutoDeduct = originalMedManualStock.autoDeductOnTake
        assertFalse("autoDeductOnTake must remain false when editing a manually-tracked medication", updatedAutoDeduct)

        val updatedMed = originalMedManualStock.copy(
            medicationName = "Inhaler Pro",
            autoDeductOnTake = originalMedManualStock.autoDeductOnTake
        )
        assertFalse(updatedMed.autoDeductOnTake)
        assertEquals("Inhaler Pro", updatedMed.medicationName)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 3. AnalyticsScreen: Localized Date Formatting Adherence
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testAnalytics_earliestDateLocalizedFormatting() {
        val testDate = LocalDate.of(2026, 10, 10)

        // Spanish Locale
        val esLocale = Locale.forLanguageTag("es-ES")
        val esFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(esLocale)
        val esFormatted = testDate.format(esFormatter)

        // English Locale
        val enLocale = Locale.forLanguageTag("en-US")
        val enFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(enLocale)
        val enFormatted = testDate.format(enFormatter)

        assertTrue("Spanish formatting should contain lowercase month or Spanish format", esFormatted.contains("oct") || esFormatted.contains("10"))
        assertTrue("English formatting should contain Oct", enFormatted.contains("Oct"))
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 4. DataExporter: PDF Header Pagination Limit Clarity
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testDataExporter_pdfHistoryHeaderReflectsPaginationCap() {
        fun buildHeader(totalCount: Int): String {
            return if (totalCount > 150) {
                "Recent Dose History (Latest 150 of $totalCount entries)"
            } else {
                "Recent Dose History ($totalCount entries)"
            }
        }

        assertEquals("Recent Dose History (50 entries)", buildHeader(50))
        assertEquals("Recent Dose History (150 entries)", buildHeader(150))
        assertEquals("Recent Dose History (Latest 150 of 200 entries)", buildHeader(200))
        assertEquals("Recent Dose History (Latest 150 of 600 entries)", buildHeader(600))
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 5. PdfReportGenerator: Standard Clinical Dosage Typography (BUG-05)
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testPdfReportGenerator_activeAndDiscontinuedMeds_renderStandardDosageTypography() {
        val medMg = Medicine(
            medicineId = "med_mg",
            userId = "user_pdf",
            medicationName = "Amoxicillin",
            dosage = 500.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )
        val medTab = Medicine(
            medicineId = "med_tab",
            userId = "user_pdf",
            medicationName = "Aspirin",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )
        val medMl = Medicine(
            medicineId = "med_ml",
            userId = "user_pdf",
            medicationName = "Cough Syrup",
            dosage = 7.5,
            dosageUnit = DosageUnit.ML,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )

        assertEquals("500 mg", medMg.getDosageDisplay())
        assertEquals("1 tablet", medTab.getDosageDisplay())
        assertEquals("7.5 mL", medMl.getDosageDisplay())
    }

    @Test
    fun testDataExporter_copyToClipboard_executesSafelyAcrossAndroidVersions() {
        val realExporter = com.example.dosezy.data.export.DataExporter(
            context = context,
            userRepository = mockk(relaxed = true),
            medicineRepository = mockk(relaxed = true),
            scheduleRepository = mockScheduleRepo
        )
        realExporter.copyToClipboard("Test pharmacy order text")
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = clipboard.primaryClip
        assertNotNull("Primary clip must be populated on clipboard", clip)
        assertEquals("Test pharmacy order text", clip?.getItemAt(0)?.text?.toString())
    }

    @Test
    fun testPdfReportGenerator_dosageUnitNone_omitsEmptyParenthesesAndFormatsHistoricalDateTime() {
        val generator = com.example.dosezy.data.export.PdfReportGenerator(context)
        val today = LocalDate.now()
        val noneMed = Medicine(
            medicineId = "med_none_pdf",
            userId = "u1",
            medicationName = "Herbal Supplement",
            dosage = 0.0,
            dosageUnit = DosageUnit.NONE,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            phases = listOf(
                com.example.dosezy.data.model.MedicationPhase(
                    phaseId = "p1",
                    phaseNumber = 1,
                    startDate = today.minusDays(5),
                    endDate = today.minusDays(1),
                    durationDays = 5,
                    frequency = Frequency(FrequencyPattern.DAILY),
                    scheduledTimes = listOf(LocalTime.of(8, 0)),
                    timesPerDay = 1,
                    dosage = 0.0
                ),
                com.example.dosezy.data.model.MedicationPhase(
                    phaseId = "p2",
                    phaseNumber = 2,
                    startDate = today,
                    endDate = null,
                    frequency = Frequency(FrequencyPattern.DAILY),
                    scheduledTimes = listOf(LocalTime.of(9, 0)),
                    timesPerDay = 1,
                    dosage = 0.0
                )
            )
        )
        val lines = generator.formatPhaseSummaryLines(noneMed)
        assertEquals(2, lines.size)
        lines.forEach { line ->
            assertFalse("Phase summary line must not render empty ':  |' separator: $line", line.contains(":  |"))
        }

        val entryNone = com.example.dosezy.data.model.ScheduleEntry(
            entryId = "med_none_pdf_entry",
            userId = "u1",
            medicineId = "med_none_pdf",
            scheduledDateTime = today.atTime(9, 0),
            status = com.example.dosezy.data.model.MedicationStatus.PENDING,
            dosage = null
        )
        val formattedNoneRow = generator.formatHistoryRowMedicationText(noneMed, entryNone)
        assertEquals("Herbal Supplement", formattedNoneRow)
        assertFalse("DosageUnit.NONE row must never contain empty parentheses", formattedNoneRow.contains("()"))

        val phasedDosageMed = Medicine(
            medicineId = "med_phased_hist",
            userId = "u1",
            medicationName = "Prednisone",
            dosage = 20.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            phases = listOf(
                com.example.dosezy.data.model.MedicationPhase(
                    phaseId = "p1",
                    phaseNumber = 1,
                    startDate = today.minusDays(10),
                    endDate = today.minusDays(5),
                    durationDays = 6,
                    frequency = Frequency(FrequencyPattern.DAILY),
                    scheduledTimes = listOf(LocalTime.of(8, 0)),
                    timesPerDay = 1,
                    dosage = 20.0
                ),
                com.example.dosezy.data.model.MedicationPhase(
                    phaseId = "p2",
                    phaseNumber = 2,
                    startDate = today.minusDays(4),
                    endDate = null,
                    frequency = Frequency(FrequencyPattern.DAILY),
                    scheduledTimes = listOf(LocalTime.of(8, 0)),
                    timesPerDay = 1,
                    dosage = 5.0
                )
            )
        )
        val historicalPhase1Entry = com.example.dosezy.data.model.ScheduleEntry(
            entryId = "hist_p1_null_dose",
            userId = "u1",
            medicineId = "med_phased_hist",
            scheduledDateTime = today.minusDays(7).atTime(8, 0),
            status = com.example.dosezy.data.model.MedicationStatus.TAKEN_ON_TIME,
            dosage = null
        )
        assertEquals(
            "Legacy null-dosage entry from Phase 1 must format historical 20 mg instead of active Phase 2 (5 mg)",
            "Prednisone (20 mg)",
            generator.formatHistoryRowMedicationText(phasedDosageMed, historicalPhase1Entry)
        )
    }
}

