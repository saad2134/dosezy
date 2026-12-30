package com.example.dosezy.domain

import android.content.Context
import com.example.dosezy.R
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.PillShape
import com.example.dosezy.utils.DosageFormatUtils
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DosageFormatUtilsTest {

    @Test
    fun testFormatDosageAmount_discreteUnits_vulgarFractions() {
        // Discrete units: TABLET and CAPSULE use vulgar fractions
        assertEquals("½", DosageFormatUtils.formatDosageAmount(0.5, DosageUnit.TABLET))
        assertEquals("1½", DosageFormatUtils.formatDosageAmount(1.5, DosageUnit.TABLET))
        assertEquals("2½", DosageFormatUtils.formatDosageAmount(2.5, DosageUnit.TABLET))
        assertEquals("¼", DosageFormatUtils.formatDosageAmount(0.25, DosageUnit.TABLET))
        assertEquals("¾", DosageFormatUtils.formatDosageAmount(0.75, DosageUnit.TABLET))
        assertEquals("1¼", DosageFormatUtils.formatDosageAmount(1.25, DosageUnit.TABLET))
        assertEquals("1¾", DosageFormatUtils.formatDosageAmount(1.75, DosageUnit.TABLET))
        assertEquals("1", DosageFormatUtils.formatDosageAmount(1.0, DosageUnit.TABLET))
        assertEquals("2", DosageFormatUtils.formatDosageAmount(2.0, DosageUnit.TABLET))
        assertEquals("0.33", DosageFormatUtils.formatDosageAmount(0.33, DosageUnit.TABLET))

        assertEquals("½", DosageFormatUtils.formatDosageAmount(0.5, DosageUnit.CAPSULE))
        assertEquals("1½", DosageFormatUtils.formatDosageAmount(1.5, DosageUnit.CAPSULE))

        // Discrete units: SACHET and SCOOP use vulgar fractions
        assertEquals("½", DosageFormatUtils.formatDosageAmount(0.5, DosageUnit.SACHET))
        assertEquals("1½", DosageFormatUtils.formatDosageAmount(1.5, DosageUnit.SACHET))
        assertEquals("1", DosageFormatUtils.formatDosageAmount(1.0, DosageUnit.SACHET))

        assertEquals("½", DosageFormatUtils.formatDosageAmount(0.5, DosageUnit.SCOOP))
        assertEquals("1½", DosageFormatUtils.formatDosageAmount(1.5, DosageUnit.SCOOP))
        assertEquals("1", DosageFormatUtils.formatDosageAmount(1.0, DosageUnit.SCOOP))
    }

    @Test
    fun testFormatDosageAmount_chemicalAndContinuousUnits_standardDecimals() {
        // Clinical Safety: MG, MCG, MEQ, ML, DROP, PUFF, SPRAY, AMPULE must strictly preserve decimal format
        assertEquals("0.5", DosageFormatUtils.formatDosageAmount(0.5, DosageUnit.MG))
        assertEquals("1.5", DosageFormatUtils.formatDosageAmount(1.5, DosageUnit.MG))
        assertEquals("500", DosageFormatUtils.formatDosageAmount(500.0, DosageUnit.MG))

        assertEquals("0.5", DosageFormatUtils.formatDosageAmount(0.5, DosageUnit.MCG))
        assertEquals("10.5", DosageFormatUtils.formatDosageAmount(10.5, DosageUnit.MEQ))

        assertEquals("2.5", DosageFormatUtils.formatDosageAmount(2.5, DosageUnit.ML))
        assertEquals("15", DosageFormatUtils.formatDosageAmount(15.0, DosageUnit.ML))

        assertEquals("0.5", DosageFormatUtils.formatDosageAmount(0.5, DosageUnit.DROP))
        assertEquals("2", DosageFormatUtils.formatDosageAmount(2.0, DosageUnit.PUFF))
        assertEquals("1", DosageFormatUtils.formatDosageAmount(1.0, DosageUnit.AMPULE))
        assertEquals("2", DosageFormatUtils.formatDosageAmount(2.0, DosageUnit.SPRAY))
    }

    @Test
    fun testFormatDosageDisplay_englishLabelsAndPluralization() {
        // Discrete units
        assertEquals("½ tablet", DosageFormatUtils.formatDosageDisplay(0.5, DosageUnit.TABLET))
        assertEquals("1 tablet", DosageFormatUtils.formatDosageDisplay(1.0, DosageUnit.TABLET))
        assertEquals("1½ tablets", DosageFormatUtils.formatDosageDisplay(1.5, DosageUnit.TABLET))
        assertEquals("2 tablets", DosageFormatUtils.formatDosageDisplay(2.0, DosageUnit.TABLET))
        assertEquals("8 tablets", DosageFormatUtils.formatDosageDisplay(8.0, DosageUnit.TABLET))

        assertEquals("½ capsule", DosageFormatUtils.formatDosageDisplay(0.5, DosageUnit.CAPSULE))
        assertEquals("1 capsule", DosageFormatUtils.formatDosageDisplay(1.0, DosageUnit.CAPSULE))
        assertEquals("1½ capsules", DosageFormatUtils.formatDosageDisplay(1.5, DosageUnit.CAPSULE))
        assertEquals("2 capsules", DosageFormatUtils.formatDosageDisplay(2.0, DosageUnit.CAPSULE))

        // Chemical strengths
        assertEquals("0.5 mg", DosageFormatUtils.formatDosageDisplay(0.5, DosageUnit.MG))
        assertEquals("500 mg", DosageFormatUtils.formatDosageDisplay(500.0, DosageUnit.MG))
        assertEquals("25 mcg", DosageFormatUtils.formatDosageDisplay(25.0, DosageUnit.MCG))
        assertEquals("10.5 mEq", DosageFormatUtils.formatDosageDisplay(10.5, DosageUnit.MEQ))

        // Liquid volume: standard mL
        assertEquals("2.5 mL", DosageFormatUtils.formatDosageDisplay(2.5, DosageUnit.ML))
        assertEquals("1 mL", DosageFormatUtils.formatDosageDisplay(1.0, DosageUnit.ML))

        // Drops, puffs, sprays, ampules
        assertEquals("1 drop", DosageFormatUtils.formatDosageDisplay(1.0, DosageUnit.DROP))
        assertEquals("3 drops", DosageFormatUtils.formatDosageDisplay(3.0, DosageUnit.DROP))
        assertEquals("1 puff", DosageFormatUtils.formatDosageDisplay(1.0, DosageUnit.PUFF))
        assertEquals("2 puffs", DosageFormatUtils.formatDosageDisplay(2.0, DosageUnit.PUFF))
        assertEquals("1 ampule", DosageFormatUtils.formatDosageDisplay(1.0, DosageUnit.AMPULE))
        assertEquals("2 ampules", DosageFormatUtils.formatDosageDisplay(2.0, DosageUnit.AMPULE))
        assertEquals("1 spray", DosageFormatUtils.formatDosageDisplay(1.0, DosageUnit.SPRAY))
        assertEquals("2 sprays", DosageFormatUtils.formatDosageDisplay(2.0, DosageUnit.SPRAY))

        // Sachets and scoops
        assertEquals("½ sachet", DosageFormatUtils.formatDosageDisplay(0.5, DosageUnit.SACHET))
        assertEquals("1 sachet", DosageFormatUtils.formatDosageDisplay(1.0, DosageUnit.SACHET))
        assertEquals("1½ sachets", DosageFormatUtils.formatDosageDisplay(1.5, DosageUnit.SACHET))
        assertEquals("2 sachets", DosageFormatUtils.formatDosageDisplay(2.0, DosageUnit.SACHET))

        assertEquals("½ scoop", DosageFormatUtils.formatDosageDisplay(0.5, DosageUnit.SCOOP))
        assertEquals("1 scoop", DosageFormatUtils.formatDosageDisplay(1.0, DosageUnit.SCOOP))
        assertEquals("1½ scoops", DosageFormatUtils.formatDosageDisplay(1.5, DosageUnit.SCOOP))
        assertEquals("2 scoops", DosageFormatUtils.formatDosageDisplay(2.0, DosageUnit.SCOOP))
    }

    @Test
    fun testNormalizeNoteCapitalization() {
        assertEquals("Take with water", DosageFormatUtils.normalizeNoteCapitalization("take with water"))
        assertEquals("Take it with water", DosageFormatUtils.normalizeNoteCapitalization("Take it with water"))
        assertEquals("With food", DosageFormatUtils.normalizeNoteCapitalization("with food"))
        assertNull(DosageFormatUtils.normalizeNoteCapitalization(""))
        assertNull(DosageFormatUtils.normalizeNoteCapitalization(null))
    }

    @Test
    fun testFormatStockQuantity() {
        assertEquals("10", DosageFormatUtils.formatStockQuantity(10.0))
        assertEquals("10.5", DosageFormatUtils.formatStockQuantity(10.5))
        assertEquals("10.25", DosageFormatUtils.formatStockQuantity(10.25))
        assertEquals("0", DosageFormatUtils.formatStockQuantity(0.0))
        assertEquals("", DosageFormatUtils.formatStockQuantity(null))
        // Guard: Verify floating point precision drift trims trailing zeros cleanly
        assertEquals("2", DosageFormatUtils.formatStockQuantity(2.0000000000000004))
        assertEquals("0", DosageFormatUtils.formatStockQuantity(0.0001))
    }

    @Test
    fun testFormatDosageAmount_floatPrecisionAndUpperBoundary() {
        // Discrete units: upper fraction boundary rounds up to next whole number
        assertEquals("1", DosageFormatUtils.formatDosageAmount(0.99999999, DosageUnit.TABLET))
        assertEquals("2", DosageFormatUtils.formatDosageAmount(1.99999999, DosageUnit.TABLET))
        assertEquals("1 tablet", DosageFormatUtils.formatDosageDisplay(0.99999999, DosageUnit.TABLET))

        // Chemical units with float precision
        assertEquals("2", DosageFormatUtils.formatDosageAmount(2.0000000000000004, DosageUnit.MG))
        assertEquals("0", DosageFormatUtils.formatDosageAmount(0.0001, DosageUnit.MG))
    }

    @Test
    fun testFormatStockUnit_chemicalStrengthsUseCountableUnitsAndBottles() {
        val context = mockk<Context>()
        every { context.getString(R.string.unit_units) } returns "units"
        every { context.getString(R.string.unit_bottle) } returns "bottle"
        every { context.getString(R.string.unit_bottles) } returns "bottles"
        every { context.getString(R.string.unit_tablet) } returns "tablet"
        every { context.getString(R.string.unit_tablets) } returns "tablets"
        every { context.getString(R.string.unit_capsule) } returns "capsule"
        every { context.getString(R.string.unit_capsules) } returns "capsules"
        every { context.getString(R.string.unit_spray) } returns "spray"
        every { context.getString(R.string.unit_sprays) } returns "sprays"
        every { context.getString(R.string.unit_drop) } returns "drop"
        every { context.getString(R.string.unit_drops) } returns "drops"
        every { context.getString(R.string.unit_ml) } returns "mL"

        // Guard: Verify chemical strength units return "units" instead of displaying "mg", "mcg", or "mEq" for inventory stock (#129)
        assertEquals("units", DosageFormatUtils.formatStockUnit(context, DosageUnit.MG, PillShape.ROUND, 10.0))
        assertEquals("units", DosageFormatUtils.formatStockUnit(context, DosageUnit.MCG, PillShape.CAPSULE, 25.0))
        assertEquals("units", DosageFormatUtils.formatStockUnit(context, DosageUnit.MEQ, PillShape.ROUND, 15.0))

        // Discrete countable units inflect singular vs plural accurately based on quantity
        assertEquals("tablet", DosageFormatUtils.formatStockUnit(context, DosageUnit.TABLET, PillShape.ROUND, 1.0))
        assertEquals("tablets", DosageFormatUtils.formatStockUnit(context, DosageUnit.TABLET, PillShape.ROUND, 40.0))
        assertEquals("capsule", DosageFormatUtils.formatStockUnit(context, DosageUnit.CAPSULE, PillShape.CAPSULE, 1.0))
        assertEquals("capsules", DosageFormatUtils.formatStockUnit(context, DosageUnit.CAPSULE, PillShape.CAPSULE, 12.0))

        // Drop and liquid stock units match getStockDeductionAmount() ("drop"/"drops", "mL") while pharmacy order units still use bottles (#BUG-DROPS-STOCK-UNIT)
        assertEquals("drop", DosageFormatUtils.formatStockUnit(context, DosageUnit.DROP, PillShape.DROPS, 1.0))
        assertEquals("drops", DosageFormatUtils.formatStockUnit(context, DosageUnit.DROP, PillShape.DROPS, 20.0))
        assertEquals("mL", DosageFormatUtils.formatStockUnit(context, DosageUnit.ML, PillShape.DROPS, 15.0))
        assertEquals("spray", DosageFormatUtils.formatStockUnit(context, DosageUnit.SPRAY, PillShape.SPRAY, 1.0))
        assertEquals("sprays", DosageFormatUtils.formatStockUnit(context, DosageUnit.SPRAY, PillShape.SPRAY, 3.0))
    }

    @Test
    fun testFormatOrderUnit_chemicalStrengthsUseCountableUnitsAndBottles() {
        val context = mockk<Context>()
        every { context.getString(R.string.unit_units) } returns "units"
        every { context.getString(R.string.unit_bottle) } returns "bottle"
        every { context.getString(R.string.unit_bottles) } returns "bottles"
        every { context.getString(R.string.unit_tablet) } returns "tablet"
        every { context.getString(R.string.unit_tablets) } returns "tablets"
        every { context.getString(R.string.unit_spray) } returns "spray"
        every { context.getString(R.string.unit_sprays) } returns "sprays"
        every { context.getString(R.string.unit_drop) } returns "drop"
        every { context.getString(R.string.unit_drops) } returns "drops"
        every { context.getString(R.string.unit_ml) } returns "mL"

        // Guard: Verify order unit maps chemical strengths to units, drops to bottles, sprays to sprays, and discrete countable units pluralize (#129)
        assertEquals("units", DosageFormatUtils.formatOrderUnit(context, DosageUnit.MG, PillShape.ROUND, 60))
        assertEquals("units", DosageFormatUtils.formatOrderUnit(context, DosageUnit.MCG, PillShape.ROUND, 30))
        assertEquals("units", DosageFormatUtils.formatOrderUnit(context, DosageUnit.MEQ, PillShape.ROUND, 15))
        assertEquals("tablet", DosageFormatUtils.formatOrderUnit(context, DosageUnit.TABLET, PillShape.ROUND, 1))
        assertEquals("tablets", DosageFormatUtils.formatOrderUnit(context, DosageUnit.TABLET, PillShape.ROUND, 30))
        assertEquals("bottle", DosageFormatUtils.formatOrderUnit(context, DosageUnit.DROP, PillShape.DROPS, 1))
        assertEquals("bottles", DosageFormatUtils.formatOrderUnit(context, DosageUnit.DROP, PillShape.DROPS, 2))
        assertEquals("spray", DosageFormatUtils.formatOrderUnit(context, DosageUnit.SPRAY, PillShape.SPRAY, 1))
        assertEquals("sprays", DosageFormatUtils.formatOrderUnit(context, DosageUnit.SPRAY, PillShape.SPRAY, 120))
    }

    @Test
    fun testFormatDosageAmount_nanAndInfinity_returnsZero() {
        // Guard: Verify NaN and Infinite inputs return "0" safely (#BUG-DOSAGE-FLOAT-SANITIZATION)
        assertEquals("0", DosageFormatUtils.formatDosageAmount(Double.NaN, DosageUnit.TABLET))
        assertEquals("0", DosageFormatUtils.formatDosageAmount(Double.POSITIVE_INFINITY, DosageUnit.TABLET))
        assertEquals("0", DosageFormatUtils.formatDosageAmount(Double.NEGATIVE_INFINITY, DosageUnit.MG))
        assertEquals("0", DosageFormatUtils.formatDosageAmount(-0.0, DosageUnit.MG))
    }

    @Test
    fun testFormatStockQuantity_nanAndNegativeZero_sanitized() {
        // Guard: Verify stock quantity formatting handles null, NaN, and negative zero cleanly (#BUG-DOSAGE-FLOAT-SANITIZATION)
        assertEquals("", DosageFormatUtils.formatStockQuantity(null))
        assertEquals("", DosageFormatUtils.formatStockQuantity(Double.NaN))
        assertEquals("", DosageFormatUtils.formatStockQuantity(Double.POSITIVE_INFINITY))
        assertEquals("0", DosageFormatUtils.formatStockQuantity(-0.0))
        assertEquals("0", DosageFormatUtils.formatStockQuantity(-0.004))
    }

    @Test
    fun testFormatDoseNoteForDisplay_partialStock_phrasedCleanly() {
        // Guard: Verify raw debug bracketed stock tag is transformed into clean human-readable phrasing
        assertEquals("Took 2 of 5", DosageFormatUtils.formatDoseNoteForDisplay("[Partial Stock: Took 2 of 5]"))
        assertEquals("Took 0.5 of 1", DosageFormatUtils.formatDoseNoteForDisplay("[Partial Stock: Took 0.5 of 1]"))
        assertEquals("Took 1.25 of 2.5", DosageFormatUtils.formatDoseNoteForDisplay("[Partial Stock: Took 1.25 of 2.5]"))
    }

    @Test
    fun testFormatDoseNoteForDisplay_userNoteWithPartialStock_cleanSeparators() {
        // Guard: User clinical notes and partial stock notes are joined with bullet separators
        assertEquals("Took with food • Took 2 of 5", DosageFormatUtils.formatDoseNoteForDisplay("Took with food | [Partial Stock: Took 2 of 5]"))
        assertEquals("Took with food • Took 2 of 5", DosageFormatUtils.formatDoseNoteForDisplay("[Partial Stock: Took 2 of 5] | Took with food"))
        assertEquals("Took with food", DosageFormatUtils.formatDoseNoteForDisplay("Took with food"))
    }

    @Test
    fun testFormatDoseNoteForDisplay_internalTagsStripped() {
        // Guard: Automated internal tags like [Logged retrospectively] are stripped from UI display
        assertEquals(null, DosageFormatUtils.formatDoseNoteForDisplay("[Logged retrospectively]"))
        assertEquals("Took with food", DosageFormatUtils.formatDoseNoteForDisplay("Took with food | [Logged retrospectively]"))
        assertEquals("Took with food • Took 2 of 5", DosageFormatUtils.formatDoseNoteForDisplay("Took with food | [Partial Stock: Took 2 of 5] | [Logged retrospectively]"))
        assertEquals(null, DosageFormatUtils.formatDoseNoteForDisplay(null))
        assertEquals(null, DosageFormatUtils.formatDoseNoteForDisplay(""))
        assertEquals(null, DosageFormatUtils.formatDoseNoteForDisplay("   "))
    }

    @Test
    fun testExtractUserNote() {
        // Guard: Pre-populating note editing dialogs strips system tags and leaves purely user-authored text
        assertEquals("", DosageFormatUtils.extractUserNote("[Partial Stock: Took 2 of 5]"))
        assertEquals("With food", DosageFormatUtils.extractUserNote("With food | [Partial Stock: Took 2 of 5]"))
        assertEquals("With food", DosageFormatUtils.extractUserNote("With food | [Logged retrospectively]"))
        assertEquals("", DosageFormatUtils.extractUserNote("[Logged retrospectively]"))
        assertEquals("", DosageFormatUtils.extractUserNote(null))
        assertEquals("", DosageFormatUtils.extractUserNote(""))
    }

    @Test
    fun testFormatAndExtractNote_stripsCanonicalAndAllLocalizedLegacyRetrospectiveTags() {
        val localizedTags = listOf(
            DosageFormatUtils.CANONICAL_RETROSPECTIVE_TAG,
            "[تم التسجيل بأثر رجعي]",
            "[রেট্রোস্পেক্টিভভাবে নথিভুক্ত]",
            "[Nachträglich erfasst]",
            "[Registrado retrospectivamente]",
            "[Enregistré rétrospectivement]",
            "[पूर्वव्यापी रूप से दर्ज]",
            "[Registrato retroattivamente]",
            "[遡及記録済み]",
            "[Зарегистрировано задним числом]",
            "[事后补录]"
        )

        localizedTags.forEach { tag ->
            assertEquals("Pure audit tag '$tag' must format to null", null, DosageFormatUtils.formatDoseNoteForDisplay(tag))
            assertEquals("Combined audit tag '$tag' must strip cleanly for display", "With dinner", DosageFormatUtils.formatDoseNoteForDisplay("with dinner | $tag"))
            assertEquals("Editor extraction must strip '$tag'", "With dinner", DosageFormatUtils.extractUserNote("With dinner | $tag"))
            assertEquals("Pure audit tag '$tag' must extract as empty string", "", DosageFormatUtils.extractUserNote(tag))
        }
    }

    @Test
    fun testFormatDosageAmountAndDisplay_iuGramsAndNone() {
        assertEquals("2000", DosageFormatUtils.formatDosageAmount(2000.0, DosageUnit.IU))
        assertEquals("2000 IU", DosageFormatUtils.formatDosageDisplay(2000.0, DosageUnit.IU))
        assertEquals("1.5 g", DosageFormatUtils.formatDosageDisplay(1.5, DosageUnit.G))

        // DosageUnit.NONE with 0.0 hides numeric amount and unit cleanly for blank supplement dosing (#189)
        assertEquals("", DosageFormatUtils.formatDosageAmount(0.0, DosageUnit.NONE))
        assertEquals("", DosageFormatUtils.formatDosageDisplay(0.0, DosageUnit.NONE))

        // Combine dosage and optional MedicationForm cleanly (#189)
        assertEquals("2000 IU • Gelcap", DosageFormatUtils.formatDosageWithForm("2000 IU", "Gelcap"))
        assertEquals("Gelcap", DosageFormatUtils.formatDosageWithForm("", "Gelcap"))
        assertEquals("500 mg", DosageFormatUtils.formatDosageWithForm("500 mg", null))
        assertEquals("", DosageFormatUtils.formatDosageWithForm("", null))
    }

    @Test
    fun testHasDistinctTakenAt_andFormatTakenAtDisplay() {
        val scheduled = java.time.LocalDateTime.of(2030, 6, 1, 8, 0)
        org.junit.Assert.assertFalse(com.example.dosezy.utils.TimeFormatUtils.hasDistinctTakenAt(scheduled, null))
        org.junit.Assert.assertFalse(com.example.dosezy.utils.TimeFormatUtils.hasDistinctTakenAt(scheduled, scheduled.plusSeconds(20)))
        org.junit.Assert.assertTrue(com.example.dosezy.utils.TimeFormatUtils.hasDistinctTakenAt(scheduled, scheduled.plusMinutes(5)))
        org.junit.Assert.assertTrue(com.example.dosezy.utils.TimeFormatUtils.hasDistinctTakenAt(scheduled, scheduled.plusDays(1)))

        val sameDay = com.example.dosezy.utils.TimeFormatUtils.formatTakenAtDisplay(
            scheduledDateTime = scheduled,
            takenAt = scheduled.plusMinutes(42),
            timeFormat = com.example.dosezy.data.model.TimeFormat.HOUR_24,
            locale = java.util.Locale.US
        )
        assertEquals("08:42", sameDay)
    }

    @Test
    fun testDosageUnitNone_returnsEmptyEvenWithPositiveResidualDose() {
        assertEquals("", DosageFormatUtils.formatDosageDisplay(2.0, DosageUnit.NONE))
        val context = io.mockk.mockk<android.content.Context>(relaxed = true)
        assertEquals("", DosageFormatUtils.formatLocalizedDosageDisplay(context, 2.0, DosageUnit.NONE))
    }

    @Test
    fun testFormatLocalizedPharmacyItemMeta_usesActivePhaseFractionAndForm() {
        val context = io.mockk.mockk<Context>()
        every { context.getString(R.string.unit_tablet) } returns "tablet"
        every { context.getString(R.string.unit_tablets) } returns "tablets"
        every { context.getString(R.string.med_form_tablet) } returns "Tablet"

        val today = java.time.LocalDate.of(2026, 8, 15)
        val med = com.example.dosezy.data.model.Medicine(
            medicineId = "m_ph_meta",
            userId = "u1",
            medicationName = "Prednisone",
            dosage = 2.0,
            dosageUnit = DosageUnit.TABLET,
            medicationForm = com.example.dosezy.data.model.MedicationForm.TABLET,
            timesPerDay = 1,
            frequency = com.example.dosezy.data.model.Frequency(com.example.dosezy.data.model.FrequencyPattern.DAILY),
            scheduledTimes = listOf(java.time.LocalTime.of(8, 0)),
            phases = listOf(
                com.example.dosezy.data.model.MedicationPhase(
                    phaseId = "p1",
                    phaseNumber = 1,
                    startDate = today.minusDays(10),
                    endDate = today.minusDays(1),
                    durationDays = 10,
                    frequency = com.example.dosezy.data.model.Frequency(com.example.dosezy.data.model.FrequencyPattern.DAILY),
                    scheduledTimes = listOf(java.time.LocalTime.of(8, 0)),
                    timesPerDay = 1,
                    dosage = 2.0
                ),
                com.example.dosezy.data.model.MedicationPhase(
                    phaseId = "p2",
                    phaseNumber = 2,
                    startDate = today,
                    endDate = null,
                    frequency = com.example.dosezy.data.model.Frequency(com.example.dosezy.data.model.FrequencyPattern.DAILY),
                    scheduledTimes = listOf(java.time.LocalTime.of(8, 0)),
                    timesPerDay = 1,
                    dosage = 0.5
                )
            )
        )

        val meta = DosageFormatUtils.formatLocalizedPharmacyItemMeta(context, med, date = today)
        assertEquals("½ tablet • Tablet", meta)

        val noneMed = med.copy(dosageUnit = DosageUnit.NONE, medicationForm = null, phases = null)
        assertEquals("", DosageFormatUtils.formatLocalizedPharmacyItemMeta(context, noneMed, date = today))
    }

    @Test
    fun isBottleOrderContainer_doesNotTreatMgOrMlOrIuDropsShapeAsBottle() {
        assertTrue(
            DosageFormatUtils.isBottleOrderContainer(
                com.example.dosezy.data.model.DosageUnit.DROP,
                com.example.dosezy.data.model.PillShape.ROUND
            )
        )
        assertTrue(
            DosageFormatUtils.isBottleOrderContainer(
                com.example.dosezy.data.model.DosageUnit.NONE,
                com.example.dosezy.data.model.PillShape.DROPS
            )
        )
        assertFalse(
            "IU drops (e.g. Vitamin D) with DROPS shape should not coerce to bottle unit",
            DosageFormatUtils.isBottleOrderContainer(
                com.example.dosezy.data.model.DosageUnit.IU,
                com.example.dosezy.data.model.PillShape.DROPS
            )
        )
        assertFalse(
            "MG dosage with DROPS shape should preserve mg calculation instead of bottle container",
            DosageFormatUtils.isBottleOrderContainer(
                com.example.dosezy.data.model.DosageUnit.MG,
                com.example.dosezy.data.model.PillShape.DROPS
            )
        )
        assertFalse(
            "ML dosage with DROPS shape should sum mL instead of bottles",
            DosageFormatUtils.isBottleOrderContainer(
                com.example.dosezy.data.model.DosageUnit.ML,
                com.example.dosezy.data.model.PillShape.DROPS
            )
        )
    }
}
