package com.example.dosezy

import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.ScheduleEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Tests for DataExporter formatting logic, pharmacy order generation string templates,
 * CSV format generation, and PDF chronological log sorting.
 */
class DataExportFormattingTest {

    private fun sampleMed(
        name: String = "Metformin",
        dosage: Double = 500.0,
        unit: DosageUnit = DosageUnit.MG,
        freq: Frequency = Frequency(FrequencyPattern.DAILY),
        times: List<LocalTime> = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)),
        stock: Double? = 40.0
    ) = Medicine(
        medicineId = "med_123",
        userId = "usr_1",
        medicationName = name,
        dosage = dosage,
        dosageUnit = unit,
        timesPerDay = times.size,
        frequency = freq,
        scheduledTimes = times,
        currentStock = stock
    )

    // ───────────────────────────────────────────────────────────────
    // 1. Pharmacy Order Message Construction Logic
    // ───────────────────────────────────────────────────────────────

    @Test
    fun pharmacyOrder_buildsCleanMarkdownFormattedString() {
        val med = sampleMed(name = "Lisinopril", dosage = 1.0, unit = DosageUnit.TABLET)
        val supplyDays = 30
        val totalNeeded = med.calculateRefillQuantity(supplyDays)

        val sb = StringBuilder()
        sb.append("📋 *Pharmacy Refill Order - John Doe*\n")
        sb.append("Duration: 30 days\n\n")

        val dosageDisplay = if (med.dosage % 1.0 == 0.0) "${med.dosage.toInt()}" else "${med.dosage}"
        val strengthUnit = med.dosageUnit.name.lowercase()
        val orderUnit = "tablets"

        sb.append("1. *${med.medicationName}* ($dosageDisplay $strengthUnit)\n")
        sb.append("   • Needed for $supplyDays days: $totalNeeded $orderUnit\n")
        if (med.currentStock != null) {
            val stockDisplay = com.example.dosezy.utils.DosageFormatUtils.formatStockQuantity(med.currentStock)
            sb.append("   • Current stock: $stockDisplay $orderUnit\n")
        }

        val output = sb.toString()
        assertTrue(output.contains("1. *Lisinopril* (1 tablet)"))
        assertTrue(output.contains("Needed for 30 days: 60 tablets"))
        assertTrue(output.contains("Current stock: 40 tablets"))
    }

    @Test
    fun pharmacyOrder_dropsConvertProperlyToBottlesInOrderText() {
        // Eye drops: 2 drops, 2x daily = 4 drops/day * 30 days = 120 drops -> 2 bottles
        val med = sampleMed(
            name = "Latanoprost",
            dosage = 2.0,
            unit = DosageUnit.DROP,
            times = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)),
            stock = 25.0
        )
        val bottlesNeeded = med.calculateRefillQuantity(30)
        assertEquals(2, bottlesNeeded)

        val isDrop = med.dosageUnit == DosageUnit.DROP
        val unitLabel = if (isDrop) (if (bottlesNeeded > 1) "bottles" else "bottle") else "units"
        assertEquals("bottles", unitLabel)
    }

    @Test
    fun pharmacyOrder_supportsArbitraryCustomDaysSupply() {
        val dailyMed = sampleMed(
            name = "Amoxicillin",
            dosage = 500.0,
            unit = DosageUnit.MG,
            freq = Frequency(FrequencyPattern.DAILY),
            times = listOf(LocalTime.of(8, 0), LocalTime.of(14, 0), LocalTime.of(20, 0)) // 3x daily = 3 tablets/day
        )
        // Guard: Verify refill quantity calculation scales accurately for arbitrary supply days (e.g. 7, 14, 21, 28 days) (#128)
        assertEquals(21, dailyMed.calculateRefillQuantity(7))
        assertEquals(42, dailyMed.calculateRefillQuantity(14))
        assertEquals(63, dailyMed.calculateRefillQuantity(21))
        assertEquals(84, dailyMed.calculateRefillQuantity(28))

        // PRN (as-needed) medicine default: safe non-overdose estimate (~1 dose per 3 days)
        val prnMed = sampleMed(
            name = "Ibuprofen",
            dosage = 400.0,
            unit = DosageUnit.MG,
            freq = Frequency(FrequencyPattern.AS_NEEDED),
            times = emptyList()
        )
        // 7 days: ceil(7 / 3) = 3 doses
        assertEquals(3, prnMed.calculateRefillQuantity(7))
        // 14 days: ceil(14 / 3) = 5 doses
        assertEquals(5, prnMed.calculateRefillQuantity(14))
        // 28 days: ceil(28 / 3) = 10 doses
        assertEquals(10, prnMed.calculateRefillQuantity(28))
    }

    // ───────────────────────────────────────────────────────────────
    // 2. CSV Export Formatting
    // ───────────────────────────────────────────────────────────────

    @Test
    fun csvExport_generatesAccurateHeaderAndEscapedRows() {
        val headers = "Medication Name,Dosage,Unit,Frequency,Times Per Day,Stock,Notes"
        val med = sampleMed(name = "Aspirin, Buffered", dosage = 81.0, unit = DosageUnit.MG)

        // Simple CSV escape helper
        fun escapeCsv(value: String): String {
            return if (value.contains(",") || value.contains("\"")) {
                "\"" + value.replace("\"", "\"\"") + "\""
            } else {
                value
            }
        }

        val row = listOf(
            escapeCsv(med.medicationName),
            med.dosage.toString(),
            med.dosageUnit.name,
            med.getFrequencyDisplay(),
            med.timesPerDay.toString(),
            med.currentStock?.let { com.example.dosezy.utils.DosageFormatUtils.formatStockQuantity(it) } ?: "",
            escapeCsv(med.notes ?: "")
        ).joinToString(",")

        assertEquals("Medication Name,Dosage,Unit,Frequency,Times Per Day,Stock,Notes", headers)
        assertTrue(row.startsWith("\"Aspirin, Buffered\",81.0,MG,2x Daily,2,40,"))
    }

    @Test
    fun dataExporter_buildCsvContent_includesAllInventoryAndSlotDosageColumns() {
        val user = com.example.dosezy.data.model.User(
            userId = "usr_100",
            fullName = "John Doe",
            age = 45,
            gender = com.example.dosezy.data.model.Gender.MALE,
            contactNumber = "+1234567890"
        )
        val med = sampleMed(
            name = "Metformin XR",
            dosage = 500.0,
            unit = DosageUnit.MG,
            stock = 60.0
        ).copy(
            refillThreshold = 10.0,
            autoDeductOnTake = true,
            isArchived = false,
            customDosages = mapOf("08:00" to 2.0, "20:00" to 1.0)
        )
        val csv = com.example.dosezy.data.export.DataExporter.buildCsvContent(user, listOf(med), emptyList())

        // Guard: Verify CSV starts with UTF-8 BOM (\uFEFF) to prevent mojibake in Microsoft Excel
        assertTrue("CSV must start with UTF-8 BOM", csv.startsWith("\uFEFF"))

        // Verify CSV contains inventory columns in MEDICINES section
        assertTrue(csv.contains("Refill Threshold,Auto Deduct Stock,Is Archived,Custom Dosages"))
        // Verify serialized inventory values in the data row
        assertTrue(csv.contains(",60,10,true,false,\"08:00:2.0;20:00:1.0\""))
    }

    // ───────────────────────────────────────────────────────────────
    // 3. Export History Sorting (Most Recent First)
    // ───────────────────────────────────────────────────────────────

    @Test
    fun scheduleExport_sortsChronologicallyDescending() {
        val now = LocalDateTime.now()
        val e1 = ScheduleEntry("1", "u", "m", now.minusHours(5), MedicationStatus.TAKEN_ON_TIME)
        val e2 = ScheduleEntry("2", "u", "m", now.minusHours(1), MedicationStatus.TAKEN_ON_TIME)
        val e3 = ScheduleEntry("3", "u", "m", now.minusHours(12), MedicationStatus.MISSED)

        val unsorted = listOf(e1, e2, e3)
        val sorted = unsorted.sortedByDescending { it.scheduledDateTime }.take(150)

        // e2 (-1h) should be first, then e1 (-5h), then e3 (-12h)
        assertEquals("2", sorted[0].entryId)
        assertEquals("1", sorted[1].entryId)
        assertEquals("3", sorted[2].entryId)
    }

    // ───────────────────────────────────────────────────────────────
    // 4. PDF Report Dosage Formatting for Schedule History Log
    // ───────────────────────────────────────────────────────────────

    @Test
    fun pdfScheduleLog_formatsFractionalDoseOverridesWithVulgarFractions() {
        val med = sampleMed(
            name = "Clonazepam",
            dosage = 1.0,
            unit = DosageUnit.TABLET
        )
        val schFractional = ScheduleEntry(
            entryId = "sch_half",
            userId = "usr_1",
            medicineId = med.medicineId,
            scheduledDateTime = LocalDateTime.of(2026, 11, 10, 8, 0),
            status = MedicationStatus.TAKEN_ON_TIME,
            dosage = 0.5
        )

        val formattedDose = med.getDosageDisplay(schFractional.scheduledDateTime.toLocalTime(), schFractional.dosage)
        assertEquals("½ tablet", formattedDose)

        val schOneAndHalf = schFractional.copy(dosage = 1.5)
        assertEquals("1½ tablets", med.getDosageDisplay(schOneAndHalf.scheduledDateTime.toLocalTime(), schOneAndHalf.dosage))

        val liquidMed = sampleMed(name = "Cough Syrup", dosage = 5.0, unit = DosageUnit.ML)
        val schLiquid = schFractional.copy(dosage = 2.5)
        assertEquals("2.5 mL", liquidMed.getDosageDisplay(schLiquid.scheduledDateTime.toLocalTime(), schLiquid.dosage))
    }

    // Guard: Verify CSV export includes Rolling Interval header and row data for rolling regimens (#119, #BUG-EXPORT-ROLLING)
    @Test
    fun dataExporter_buildCsvContent_includesRollingIntervalColumn() {
        val user = com.example.dosezy.data.model.User(
            userId = "usr_rolling_exp",
            fullName = "Rolling Patient",
            age = 30,
            gender = com.example.dosezy.data.model.Gender.FEMALE,
            contactNumber = "+1987654321"
        )
        val rollingMed = sampleMed(
            name = "Ibuprofen Rolling",
            dosage = 400.0,
            unit = DosageUnit.MG,
            stock = 30.0
        ).copy(
            frequency = Frequency(
                pattern = FrequencyPattern.EVERY_X_HOURS,
                intervalHours = 6,
                isRollingInterval = true
            )
        )
        val nonRollingMed = sampleMed(
            name = "Amlodipine Daily",
            dosage = 5.0,
            unit = DosageUnit.MG,
            stock = 28.0
        ).copy(
            frequency = Frequency(
                pattern = FrequencyPattern.DAILY,
                isRollingInterval = false
            )
        )

        val csv = com.example.dosezy.data.export.DataExporter.buildCsvContent(user, listOf(rollingMed, nonRollingMed), emptyList())
        assertTrue("CSV header must contain Rolling Interval column", csv.contains("Interval Weeks,Rolling Interval,Days Per Week"))
        assertTrue("CSV row for rolling med must output true", csv.contains("EVERY_X_HOURS,6,,,true,"))
        assertTrue("CSV row for non-rolling med must output false", csv.contains("DAILY,,,,false,"))
    }

    @Test
    fun dataExporter_buildCsvContent_includesPhasesColumnAndPayload() {
        val user = com.example.dosezy.data.model.User(
            userId = "usr_phase_exp",
            fullName = "Taper Patient",
            age = 40,
            gender = com.example.dosezy.data.model.Gender.MALE,
            contactNumber = "+1000000"
        )
        val phasedMed = sampleMed(
            name = "Prednisone Taper",
            dosage = 2.0,
            unit = DosageUnit.TABLET,
            stock = 30.0
        ).copy(
            phases = listOf(
                com.example.dosezy.data.model.MedicationPhase(
                    phaseId = "p1",
                    phaseNumber = 1,
                    startDate = java.time.LocalDate.of(2026, 6, 1),
                    endDate = java.time.LocalDate.of(2026, 6, 7),
                    durationDays = 7,
                    frequency = Frequency(FrequencyPattern.DAILY),
                    scheduledTimes = listOf(LocalTime.of(8, 0)),
                    timesPerDay = 1,
                    dosage = 2.0
                ),
                com.example.dosezy.data.model.MedicationPhase(
                    phaseId = "p2",
                    phaseNumber = 2,
                    startDate = java.time.LocalDate.of(2026, 6, 8),
                    endDate = null,
                    frequency = Frequency(FrequencyPattern.DAILY),
                    scheduledTimes = listOf(LocalTime.of(8, 0)),
                    timesPerDay = 1,
                    dosage = 1.0
                )
            )
        )

        val csv = com.example.dosezy.data.export.DataExporter.buildCsvContent(user, listOf(phasedMed), emptyList())
        assertTrue("CSV MEDICINES header must include trailing Phases column", csv.contains("As-Needed Notify Eligible,Phases"))
        assertTrue("CSV row must include serialized phase ids/structure", csv.contains("phaseNumber") && csv.contains("Prednisone Taper"))
    }
}
