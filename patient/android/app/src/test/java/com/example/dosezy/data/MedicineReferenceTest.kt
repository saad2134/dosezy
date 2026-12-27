/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.data

import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.PillShape
import com.example.dosezy.data.reference.MedicineReferenceIndex
import com.example.dosezy.data.reference.MedicineReferenceParser
import com.example.dosezy.data.reference.MedicineReferenceVariant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MedicineReferenceTest {

    private val sampleTsv = """
        # Dosezy offline US medicine reference. Source: openFDA NDC Directory
        # name	generic	variants: strength|dosage_form|route|R=prescription,O=OTC|combination_ingredients joined by ^
        Lisinopril	Lisinopril	2.5 mg|Tablet|Oral|R|^10 mg|Tablet|Oral|R|^20 mg|Tablet|Oral|R|
        Zestril	Lisinopril	10 mg|Tablet|Oral|R|
        Tylenol	Acetaminophen	325 mg|Tablet|Oral|O|^500 mg|Tablet, film coated|Oral|O|^160 mg/5 mL|Suspension|Oral|O|
        Norco	Hydrocodone Bitartrate and Acetaminophen	|Tablet|Oral|R|Acetaminophen 325 mg; Hydrocodone Bitartrate 5 mg
        Albuterol	Albuterol Sulfate	90 mcg|Aerosol, metered|Respiratory (inhalation)|R|
        Insulin Glargine	Insulin Glargine	100 USP units/mL|Injection, solution|Subcutaneous|R|
        Potassium Chloride	Potassium Chloride	20 meq|Tablet, extended release|Oral|R|^1.5 g|Powder, for solution|Oral|R|
        Advil	Ibuprofen	200 mg|Tablet, coated|Oral|O||^256 mg|Tablet, coated|Oral|O||Ibuprofen Sodium
        malformed row without enough columns
        Broken	Broken	only|two
    """.trimIndent()

    private val products = MedicineReferenceParser.parse(sampleTsv.lineSequence())
    private val index = MedicineReferenceIndex(products)
    private fun product(name: String) = products.first { it.name == name }

    @Test
    fun parser_groupsVariantsAndSkipsMalformedRows() {
        assertEquals(8, products.size)
        assertEquals(listOf("2.5 mg", "10 mg", "20 mg"), product("Lisinopril").variants.map { it.strength })
        val norco = product("Norco").variants.single()
        assertEquals("", norco.strength)
        assertEquals("Acetaminophen 325 mg; Hydrocodone Bitartrate 5 mg", norco.combinationIngredients)
        assertTrue(norco.isPrescription)
        assertFalse(product("Tylenol").variants.first().isPrescription)
    }

    @Test
    fun search_returnsOneRowPerMedicine_nameMatchesFirst() {
        val results = index.search("lisin")
        // One Lisinopril row (not one per strength), then Zestril via its generic name
        assertEquals(listOf("Lisinopril", "Zestril"), results.map { it.name })
    }

    @Test
    fun search_findsBrandByGenericAndCombinationIngredients() {
        val names = index.search("acetaminophen").map { it.name }
        assertTrue("Tylenol" in names)
        assertTrue("Norco" in names)
        assertEquals(listOf("Norco"), index.search("hydrocodone").map { it.name })
    }

    @Test
    fun search_ignoresCaseAndRequiresTwoCharacters() {
        assertEquals("Tylenol", index.search("TYLENOL")[0].name)
        assertTrue(index.search("t").isEmpty())
        assertTrue(index.search("   ").isEmpty())
        assertTrue(index.search("zzzz-not-a-drug").isEmpty())
        assertEquals(1, index.search("li", limit = 1).size)
    }

    @Test
    fun strengthDose_fillsAmountAndUnitForSimpleStrengths() {
        val lisinopril = product("Lisinopril").variants
        assertEquals("2.5" to DosageUnit.MG, lisinopril[0].strengthDose())
        assertEquals("10" to DosageUnit.MG, lisinopril[1].strengthDose())
        assertEquals("90" to DosageUnit.MCG, product("Albuterol").variants.single().strengthDose())
        val potassium = product("Potassium Chloride").variants
        assertEquals("20" to DosageUnit.MEQ, potassium[0].strengthDose())
        // Grams and IU map directly to native DosageUnit.G and DosageUnit.IU
        assertEquals("1.5" to DosageUnit.G, potassium[1].strengthDose())
        assertEquals("1000" to DosageUnit.IU, MedicineReferenceVariant("1000 IU", "Capsule", "Oral", false, "").strengthDose())
    }

    @Test
    fun strengthDose_isNullForConcentrationsCombinationsAndUnsupportedUnits() {
        // Guard: A liquid concentration is not a dose; the amount must come from the prescription
        assertNull(product("Tylenol").variants.first { it.dosageForm == "Suspension" }.strengthDose())
        assertNull(product("Norco").variants.single().strengthDose())
        assertNull(product("Insulin Glargine").variants.single().strengthDose())
    }

    @Test
    fun suggestedDosageUnit_mapsFormsAndLeavesUnsafeOnesAlone() {
        assertEquals(DosageUnit.TABLET, product("Norco").variants.single().suggestedDosageUnit())
        assertEquals(DosageUnit.ML, product("Tylenol").variants.first { it.dosageForm == "Suspension" }.suggestedDosageUnit())
        assertEquals(DosageUnit.PUFF, product("Albuterol").variants.single().suggestedDosageUnit())
        // Guard: Injections (e.g. insulin dosed in units) must not be forced into a wrong unit
        assertNull(product("Insulin Glargine").variants.single().suggestedDosageUnit())
        val eyeDrops = MedicineReferenceVariant("5 mg/mL", "Solution", "Ophthalmic", true, "")
        assertEquals(DosageUnit.DROP, eyeDrops.suggestedDosageUnit())
        assertEquals(DosageUnit.DROP, MedicineReferenceVariant("0.5 mg/mL", "Emulsion", "Ophthalmic", true, "").suggestedDosageUnit())
        assertEquals(DosageUnit.ML, MedicineReferenceVariant("0.5 mg/mL", "Mouthwash", "Oral", false, "").suggestedDosageUnit())
        assertEquals(DosageUnit.SPRAY, MedicineReferenceVariant("0.5 mg/mL", "Spray", "Nasal", false, "").suggestedDosageUnit())
        assertEquals(DosageUnit.AMPULE, MedicineReferenceVariant("5 mg", "Ampule", "Oral", true, "").suggestedDosageUnit())
        assertEquals(DosageUnit.SACHET, MedicineReferenceVariant("50 mg", "Packet", "Oral", true, "").suggestedDosageUnit())
        assertEquals(DosageUnit.CAPSULE, MedicineReferenceVariant("500 mg", "Capsule", "Oral", true, "").suggestedDosageUnit())
        // Concentrations like 0.5 mg/mL never autofill numeric amount into Dosage
        assertNull(MedicineReferenceVariant("0.5 mg/mL", "Spray", "Nasal", false, "").strengthDose())
    }

    @Test
    fun optionLabel_namesFormOnlyWhenProductHasSeveral() {
        assertFalse(product("Lisinopril").hasMultipleForms)
        assertEquals("10 mg", product("Lisinopril").variants[1].optionLabel(includeForm = false))
        val tylenol = product("Tylenol")
        assertTrue(tylenol.hasMultipleForms)
        assertEquals("160 mg/5 mL · Suspension", tylenol.variants[2].optionLabel(includeForm = true))
        assertEquals("Acetaminophen 325 mg; Hydrocodone Bitartrate 5 mg", product("Norco").variants.single().optionLabel(includeForm = false))
    }

    @Test
    fun notesText_describesChosenVariant() {
        assertEquals("Lisinopril 10 mg (Tablet)", product("Lisinopril").variants[1].notesText("Lisinopril"))
        assertEquals(
            "Acetaminophen 325 mg; Hydrocodone Bitartrate 5 mg (Tablet)",
            product("Norco").variants.single().notesText("Hydrocodone Bitartrate and Acetaminophen")
        )
    }

    @Test
    fun genericOverride_isSearchableAndUsedInNotes() {
        assertEquals(listOf("Advil"), index.search("ibuprofen sodium").map { it.name })
        val advil = product("Advil").variants
        assertEquals("Ibuprofen 200 mg (Tablet, coated)", advil[0].notesText("Ibuprofen"))
        assertEquals("Ibuprofen Sodium 256 mg (Tablet, coated)", advil[1].notesText("Ibuprofen"))
    }

    @Test
    fun summaryLine_showsGenericFormsAndStrengthPreview() {
        assertEquals("Lisinopril · Tablet · 10 mg", product("Zestril").summaryLine())
        assertEquals("Tablet · 2.5 mg, 10 mg, 20 mg", product("Lisinopril").summaryLine())
        assertEquals("Acetaminophen · Tablet, Tablet, film coated… · 325 mg, 500 mg, 160 mg/5 mL", product("Tylenol").summaryLine())
    }

    @Test
    fun suggestedPillShape_andSupplementalNotes_autofillFieldsWithoutRedundantNote() {
        // Forms map to PillShape visuals
        assertEquals(PillShape.ROUND, product("Lisinopril").variants[1].suggestedPillShape())
        assertEquals(PillShape.LIQUID, product("Tylenol").variants.first { it.dosageForm == "Suspension" }.suggestedPillShape())
        assertEquals(PillShape.INHALER, product("Albuterol").variants.single().suggestedPillShape())
        assertEquals(PillShape.INJECTION, product("Insulin Glargine").variants.single().suggestedPillShape())
        assertEquals(PillShape.CAPSULE, MedicineReferenceVariant("500 mg", "Capsule", "Oral", true, "").suggestedPillShape())
        assertEquals(PillShape.SPRAY, MedicineReferenceVariant("50 mcg", "Spray", "Nasal", false, "").suggestedPillShape())
        assertEquals(PillShape.DROPS, MedicineReferenceVariant("5 mg/mL", "Solution", "Ophthalmic", true, "").suggestedPillShape())
        assertEquals(PillShape.PATCH, MedicineReferenceVariant("21 mg", "Patch", "Transdermal", false, "").suggestedPillShape())
        assertEquals(PillShape.SACHET, MedicineReferenceVariant("50 mg", "Packet", "Oral", true, "").suggestedPillShape())

        // Standard single-ingredient prefill leaves doctor notes empty (name, strength, and form belong in their own fields)
        assertEquals("", product("Lisinopril").variants[1].supplementalNotesText(doseAutofilled = true))
        // Concentrations not parsed into dosage and combination ingredients preserve only supplemental details
        assertEquals("160 mg/5 mL", product("Tylenol").variants.first { it.dosageForm == "Suspension" }.supplementalNotesText(doseAutofilled = false))
        assertEquals("Acetaminophen 325 mg; Hydrocodone Bitartrate 5 mg", product("Norco").variants.single().supplementalNotesText(doseAutofilled = false))
    }

    @Test
    fun suggestedMedicationForm_mapsFdaFormsIncludingGelcapAndInhalation() {
        assertEquals(
            com.example.dosezy.data.model.MedicationForm.GELCAP,
            MedicineReferenceVariant("200 mg", "Capsule, liquid filled", "Oral", false, "").suggestedMedicationForm()
        )
        assertEquals(
            com.example.dosezy.data.model.MedicationForm.GELCAP,
            MedicineReferenceVariant("200 mg", "Gelcap", "Oral", false, "").suggestedMedicationForm()
        )
        assertEquals(
            com.example.dosezy.data.model.MedicationForm.TABLET,
            product("Lisinopril").variants[1].suggestedMedicationForm()
        )
        assertEquals(
            com.example.dosezy.data.model.MedicationForm.INHALATION,
            product("Albuterol").variants.single().suggestedMedicationForm()
        )
        assertEquals(
            com.example.dosezy.data.model.MedicationForm.INJECTION,
            product("Insulin Glargine").variants.single().suggestedMedicationForm()
        )
        assertEquals(
            com.example.dosezy.data.model.MedicationForm.DROPS,
            MedicineReferenceVariant("5 mg/mL", "Solution", "Ophthalmic", true, "").suggestedMedicationForm()
        )
    }

    @Test
    fun toggleReferenceDetailInNotes_addsAvoidsDuplicatesAndUndoesCleanly() {
        val detail = "0.5 mg/mL"

        // Add to blank notes
        val addedAlone = com.example.dosezy.ui.components.form.toggleReferenceDetailInNotes("", detail, include = true)
        assertEquals(detail, addedAlone)

        // Idempotent when already present
        val addedTwice = com.example.dosezy.ui.components.form.toggleReferenceDetailInNotes(addedAlone, detail, include = true)
        assertEquals(detail, addedTwice)

        // Undo from sole detail restores empty notes
        assertEquals("", com.example.dosezy.ui.components.form.toggleReferenceDetailInNotes(addedAlone, detail, include = false))

        // Add after existing user note and undo cleanly without disturbing user note
        val withExisting = com.example.dosezy.ui.components.form.toggleReferenceDetailInNotes("Take after meals", detail, include = true)
        assertEquals("Take after meals\n0.5 mg/mL", withExisting)
        assertEquals("Take after meals", com.example.dosezy.ui.components.form.toggleReferenceDetailInNotes(withExisting, detail, include = false))

        // Undo middle line preserves surrounding user notes
        val middleRemoved = com.example.dosezy.ui.components.form.toggleReferenceDetailInNotes("Take after meals\n0.5 mg/mL\nShake well", detail, include = false)
        assertEquals("Take after meals\nShake well", middleRemoved)
    }
}
