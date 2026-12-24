/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.data.reference

import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.MedicationForm
import com.example.dosezy.data.model.PillShape
import java.util.Locale

/**
 * One medicine from the bundled offline US reference (openFDA NDC Directory, public domain),
 * with every strength/form it is sold in. Read-only reference data: never stored in Room,
 * never synced, never sent anywhere.
 */
data class MedicineReferenceProduct(
    val name: String,
    val genericName: String,
    val variants: List<MedicineReferenceVariant>
) {
    /** Subtitle for search results: generic name (when it differs), forms and a preview of strengths. */
    fun summaryLine(): String {
        val parts = mutableListOf<String>()
        if (genericName.isNotBlank() && !genericName.equals(name, ignoreCase = true)) parts += genericName
        val forms = variants.map { it.dosageForm }.filter { it.isNotBlank() }.distinct()
        if (forms.isNotEmpty()) parts += forms.take(MAX_SUMMARY_FORMS).joinToString(", ") + if (forms.size > MAX_SUMMARY_FORMS) "…" else ""
        val strengths = variants.map { it.strength }.filter { it.isNotBlank() }.distinct()
        if (strengths.isNotEmpty()) parts += strengths.take(MAX_SUMMARY_STRENGTHS).joinToString(", ") + if (strengths.size > MAX_SUMMARY_STRENGTHS) "…" else ""
        return parts.joinToString(" · ")
    }

    /** True when the variants come in more than one dosage form, so strength options must name their form. */
    val hasMultipleForms: Boolean get() = variants.map { it.dosageForm.lowercase(Locale.ROOT) }.distinct().size > 1

    private companion object {
        const val MAX_SUMMARY_FORMS = 2
        const val MAX_SUMMARY_STRENGTHS = 3
    }
}

/** One strength + form of a product ("10 mg" tablet, "160 mg/5 mL" suspension, or a combination). */
data class MedicineReferenceVariant(
    /** Strength of a single-ingredient variant ("500 mg", "160 mg/5 mL"); blank for combinations. */
    val strength: String,
    val dosageForm: String,
    val route: String,
    val isPrescription: Boolean,
    /** Combination products only: "Acetaminophen 325 mg; Hydrocodone Bitartrate 5 mg". */
    val combinationIngredients: String,
    /** Generic name of this variant when it differs from the product's (e.g. Advil 256 mg is "Ibuprofen Sodium"). */
    val genericOverride: String = ""
) {
    /** Option label: the strength (or the combination's ingredient strengths), plus the form when the product has several. */
    fun optionLabel(includeForm: Boolean): String {
        val strengthText = strength.ifBlank { combinationIngredients }
        return when {
            strengthText.isBlank() -> dosageForm
            includeForm && dosageForm.isNotBlank() -> "$strengthText · $dosageForm"
            else -> strengthText
        }
    }

    /**
     * Dose amount + unit for a simple per-unit strength ("10 mg" -> 10 MG, "1.5 g" -> 1.5 G, "50 mcg" -> 50 MCG,
     * "20 mEq" -> 20 MEQ, "1000 IU" -> 1000 IU). Returns null for concentrations ("0.5 mg/mL", "160 mg/5 mL"),
     * combinations, and unparsed units so the caller falls back to [suggestedDosageUnit] without filling an amount.
     */
    fun strengthDose(): Pair<String, DosageUnit>? {
        val match = SIMPLE_STRENGTH.matchEntire(strength.trim()) ?: return null
        val amount = match.groupValues[1].toBigDecimalOrNull() ?: return null
        return when (match.groupValues[2].lowercase(Locale.ROOT)) {
            "mg" -> formatAmount(amount) to DosageUnit.MG
            "g" -> formatAmount(amount) to DosageUnit.G
            "mcg" -> formatAmount(amount) to DosageUnit.MCG
            "meq" -> formatAmount(amount) to DosageUnit.MEQ
            "iu" -> formatAmount(amount) to DosageUnit.IU
            else -> null
        }
    }

    /**
     * Maps the FDA dosage form to the closest dose unit. Returns null when no unit fits safely
     * (injections, creams, patches, powders) so the user's current unit is left untouched.
     */
    fun suggestedDosageUnit(): DosageUnit? {
        val form = dosageForm.lowercase(Locale.ROOT)
        val routeLower = route.lowercase(Locale.ROOT)
        return when {
            form.contains("tablet") -> DosageUnit.TABLET
            form.contains("capsule") -> DosageUnit.CAPSULE
            form.contains("inhal") || form.contains("aerosol, metered") || form.contains("powder, metered") -> DosageUnit.PUFF
            form.contains("spray") -> DosageUnit.SPRAY
            form.contains("drop") -> DosageUnit.DROP
            (routeLower.contains("ophthalmic") || routeLower.contains("otic")) &&
                (form.contains("solution") || form.contains("suspension") || form.contains("emulsion")) -> DosageUnit.DROP
            form.contains("injection") -> null
            form.contains("ampul") -> DosageUnit.AMPULE
            form.contains("sachet") || form.contains("packet") -> DosageUnit.SACHET
            form.contains("mouthwash") || form.contains("rinse") -> DosageUnit.ML
            (routeLower.contains("oral") || routeLower.contains("buccal")) && LIQUID_FORMS.any { form.contains(it) } -> DosageUnit.ML
            else -> null
        }
    }

    /**
     * Maps the FDA dosage form and route to the closest visual [PillShape] for medicine form prefill.
     * Returns null when no shape matches reliably so user's current selection stays intact.
     */
    fun suggestedPillShape(): PillShape? {
        val form = dosageForm.lowercase(Locale.ROOT)
        val routeLower = route.lowercase(Locale.ROOT)
        return when {
            form.contains("capsule") -> PillShape.CAPSULE
            form.contains("inhal") || form.contains("aerosol, metered") || form.contains("powder, metered") -> PillShape.INHALER
            form.contains("spray") -> PillShape.SPRAY
            form.contains("injection") || routeLower.contains("subcutaneous") ||
                routeLower.contains("intravenous") || routeLower.contains("intramuscular") -> PillShape.INJECTION
            form.contains("patch") -> PillShape.PATCH
            form.contains("drop") || ((routeLower.contains("ophthalmic") || routeLower.contains("otic")) &&
                (form.contains("solution") || form.contains("suspension"))) -> PillShape.DROPS
            form.contains("sachet") || form.contains("packet") || form.contains("granule") ||
                (form.contains("powder") && !form.contains("metered")) -> PillShape.SACHET
            LIQUID_FORMS.any { form.contains(it) } -> PillShape.LIQUID
            form.contains("caplet") || form.contains("oval") -> PillShape.OVAL
            form.contains("tablet") || form.contains("lozenge") || form.contains("chewable") -> PillShape.ROUND
            else -> null
        }
    }

    /**
     * Maps the FDA dosage form and route to the closest clinical [MedicationForm] label (#189).
     */
    fun suggestedMedicationForm(): MedicationForm? {
        val form = dosageForm.lowercase(Locale.ROOT)
        val routeLower = route.lowercase(Locale.ROOT)
        return when {
            form.contains("gelcap") || form.contains("softgel") ||
                (form.contains("capsule") && form.contains("liquid filled")) -> MedicationForm.GELCAP
            form.contains("capsule") -> MedicationForm.CAPSULE
            form.contains("tablet") || form.contains("caplet") || form.contains("lozenge") -> MedicationForm.TABLET
            form.contains("pill") -> MedicationForm.PILL
            form.contains("inhal") || form.contains("aerosol, metered") || form.contains("powder, metered") -> MedicationForm.INHALATION
            form.contains("spray") -> MedicationForm.SPRAY
            form.contains("injection") || routeLower.contains("subcutaneous") ||
                routeLower.contains("intravenous") || routeLower.contains("intramuscular") -> MedicationForm.INJECTION
            form.contains("patch") -> MedicationForm.PATCH
            form.contains("drop") || ((routeLower.contains("ophthalmic") || routeLower.contains("otic")) &&
                (form.contains("solution") || form.contains("suspension"))) -> MedicationForm.DROPS
            form.contains("sachet") || form.contains("packet") -> MedicationForm.SACHET
            form.contains("powder") || form.contains("granule") -> MedicationForm.POWDER
            LIQUID_FORMS.any { form.contains(it) } -> MedicationForm.LIQUID
            else -> null
        }
    }

    /**
     * Non-redundant clinical details not already represented by name, dosage/unit, or pill shape fields.
     * Returns blank for standard single-ingredient tablets/capsules so doctor notes remain clean for instructions.
     */
    fun supplementalNotesText(doseAutofilled: Boolean): String {
        return when {
            combinationIngredients.isNotBlank() -> combinationIngredients
            !doseAutofilled && strength.isNotBlank() -> strength
            else -> ""
        }
    }

    /** Reference line for empty notes: "Lisinopril 10 mg (Tablet)" or "Acetaminophen 325 mg; Hydrocodone Bitartrate 5 mg (Tablet)". */
    fun notesText(genericName: String): String {
        val what = combinationIngredients.ifBlank { listOf(genericOverride.ifBlank { genericName }, strength).filter { it.isNotBlank() }.joinToString(" ") }
        return when {
            what.isNotBlank() && dosageForm.isNotBlank() -> "$what ($dosageForm)"
            what.isNotBlank() -> what
            else -> dosageForm
        }
    }

    private companion object {
        val LIQUID_FORMS = listOf("solution", "syrup", "suspension", "elixir", "liquid", "concentrate", "emulsion")
        val SIMPLE_STRENGTH = Regex("""(\d+(?:\.\d+)?)\s*(mg|g|mcg|meq|iu)""", RegexOption.IGNORE_CASE)

        fun formatAmount(value: java.math.BigDecimal): String = value.stripTrailingZeros().toPlainString()
    }
}

/** Parses the bundled TSV (see patient/android/tools/medicine-db/build_us_medicines.py for the format). */
object MedicineReferenceParser {
    private const val COLUMN_COUNT = 3
    private const val VARIANT_FIELD_COUNT = 5

    fun parse(lines: Sequence<String>): List<MedicineReferenceProduct> =
        lines.mapNotNull { parseLine(it) }.toList()

    fun parseLine(line: String): MedicineReferenceProduct? {
        if (line.isBlank() || line.startsWith("#")) return null
        val cols = line.split('\t')
        // Guard: Skip malformed rows instead of crashing the Add Medicine screen
        if (cols.size < COLUMN_COUNT || cols[0].isBlank()) return null
        val variants = cols[2].split('^').mapNotNull { raw ->
            val f = raw.split('|')
            if (f.size < VARIANT_FIELD_COUNT) return@mapNotNull null
            MedicineReferenceVariant(
                strength = f[0].trim(),
                dosageForm = f[1].trim(),
                route = f[2].trim(),
                isPrescription = f[3].trim() == "R",
                combinationIngredients = f[4].trim(),
                genericOverride = f.getOrNull(5)?.trim().orEmpty()
            )
        }
        if (variants.isEmpty()) return null
        return MedicineReferenceProduct(name = cols[0].trim(), genericName = cols[1].trim(), variants = variants)
    }
}

/**
 * In-memory search over reference products. Ranking: product name prefix, generic name prefix,
 * word-start match in name/generic/ingredients, then any substring match. Ties prefer shorter names.
 */
class MedicineReferenceIndex(products: List<MedicineReferenceProduct>) {

    private class Indexed(
        val product: MedicineReferenceProduct,
        val name: String,
        val generic: String,
        val haystack: String
    )

    private val indexed: List<Indexed> = products.map { product ->
        val name = normalize(product.name)
        val generic = normalize(product.genericName)
        val ingredients = product.variants.joinToString(" ") { normalize(it.combinationIngredients + " " + it.genericOverride) }
        Indexed(product, name, generic, "$name $generic $ingredients".trim())
    }

    val size: Int get() = indexed.size

    fun search(query: String, limit: Int = DEFAULT_LIMIT): List<MedicineReferenceProduct> {
        val q = normalize(query)
        if (q.length < MIN_QUERY_LENGTH) return emptyList()
        val wordStart = " $q"

        val scored = ArrayList<Pair<Int, Indexed>>()
        for (item in indexed) {
            val score = when {
                item.name.startsWith(q) -> 0
                item.generic.startsWith(q) -> 1
                (" " + item.haystack).contains(wordStart) -> 2
                item.haystack.contains(q) -> 3
                else -> continue
            }
            scored += score to item
        }

        return scored
            .sortedWith(compareBy<Pair<Int, Indexed>>({ it.first }, { it.second.name.length }, { it.second.name }, { it.second.generic }))
            .asSequence()
            .map { it.second.product }
            .take(limit)
            .toList()
    }

    companion object {
        const val MIN_QUERY_LENGTH = 2
        const val DEFAULT_LIMIT = 8
        private val NORMALIZE_REGEX = Regex("[^a-z0-9.%/]+")

        fun normalize(text: String): String =
            text.lowercase(Locale.ROOT).replace(NORMALIZE_REGEX, " ").trim()
    }
}
