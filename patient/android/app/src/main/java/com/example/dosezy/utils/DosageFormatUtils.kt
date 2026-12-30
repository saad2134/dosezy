/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.utils

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.example.dosezy.R
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.PillShape
import com.example.dosezy.data.model.getLocalizedName
import java.util.Locale

/**
 * Utility for formatting medication dosages and inventory stock quantities.
 * Supports vulgar fraction display for discrete units (e.g. 0.5 -> "½ tablet", 1.5 -> "1½ tablets")
 * while strictly maintaining decimal notation for chemical and liquid units (e.g. "0.5 mg", "2.5 mL")
 * in accordance with ISMP clinical medication safety guidelines (#123).
 */
object DosageFormatUtils {

    /**
     * Formats a dosage numeric amount according to the dosage unit.
     * Uses vulgar fractions (½, 1½, ¼, ¾) for discrete units (TABLET, CAPSULE).
     * Uses standard decimals (e.g. 0.5, 1.5, 2.5) for chemical/continuous units (MG, ML, etc.).
     */
    fun formatDosageAmount(dosage: Double, unit: DosageUnit): String {
        if (unit == DosageUnit.NONE && (dosage <= 0.0 || dosage.isNaN() || dosage.isInfinite())) return ""
        // Guard: Handle NaN, infinite, and non-positive dosages gracefully to prevent runtime formatting crashes
        if (dosage <= 0.0 || dosage.isNaN() || dosage.isInfinite()) return "0"

        // Discrete units: format common fractional tablet/capsule/sachet/scoop doses with vulgar fractions
        if (unit == DosageUnit.TABLET || unit == DosageUnit.CAPSULE || unit == DosageUnit.SACHET || unit == DosageUnit.SCOOP) {
            val whole = dosage.toInt()
            val frac = dosage - whole

            // Tolerance check for floating point inaccuracies
            val isHalf = Math.abs(frac - 0.5) < 0.001
            val isQuarter = Math.abs(frac - 0.25) < 0.001
            val isThreeQuarters = Math.abs(frac - 0.75) < 0.001
            // Guard: Handle upper fraction boundary (0.999+) due to IEEE 754 precision drift to prevent showing "1.0 tablet" or "2.0 tablets"
            val isNextWhole = Math.abs(frac - 1.0) < 0.001

            return when {
                frac < 0.001 -> whole.toString()
                isNextWhole -> (whole + 1).toString()
                isHalf -> if (whole == 0) "½" else "$whole½"
                isQuarter -> if (whole == 0) "¼" else "$whole¼"
                isThreeQuarters -> if (whole == 0) "¾" else "$whole¾"
                else -> formatDecimalClean(dosage)
            }
        }

        // Chemical strength and continuous/liquid units (MG, MCG, ML, etc.): strictly use decimal format
        return formatDecimalClean(dosage)
    }

    /**
     * Formats dosage amount with standard unit abbreviation (e.g. "0.5 mg", "½ tablet", "1½ tablets").
     * Supports true plural inflection for discrete units when dosage exceeds 1.0 (#F15).
     */
    fun formatDosageDisplay(dosage: Double, unit: DosageUnit): String {
        if (unit == DosageUnit.NONE) return ""
        val amountStr = formatDosageAmount(dosage, unit)
        val unitStr = getUnitAbbreviation(unit, dosage)
        return "$amountStr $unitStr"
    }

    /**
     * Composable helper formatting dosage amount with localized unit name.
     * Supports true plural inflection for discrete units when dosage exceeds 1.0 (#F15).
     */
    @Composable
    fun formatLocalizedDosageDisplay(dosage: Double, unit: DosageUnit): String {
        if (unit == DosageUnit.NONE) return ""
        val amountStr = formatDosageAmount(dosage, unit)
        val unitName = unit.getLocalizedName(dosage > 1.0)
        return "$amountStr $unitName"
    }

    /**
     * Context-based helper formatting dosage amount with localized unit name.
     * Supports true plural inflection for discrete units when dosage exceeds 1.0 (#F15).
     */
    fun formatLocalizedDosageDisplay(context: Context, dosage: Double, unit: DosageUnit): String {
        if (unit == DosageUnit.NONE) return ""
        val amountStr = formatDosageAmount(dosage, unit)
        val unitName = unit.getLocalizedName(context, dosage > 1.0)
        return "$amountStr $unitName"
    }

    fun formatDosageWithForm(dosageDisplay: String, formName: String?): String {
        val d = dosageDisplay.trim()
        val f = formName?.trim().orEmpty()
        return when {
            d.isNotEmpty() && f.isNotEmpty() -> "$d • $f"
            d.isNotEmpty() -> d
            f.isNotEmpty() -> f
            else -> ""
        }
    }

    /**
     * Formats an active medication's dosage strength and form consistently across
     * pharmacy order checklist rows and exported WhatsApp/text summaries (#BUG-PHARMACY-ROW-PARITY).
     */
    fun formatLocalizedPharmacyItemMeta(
        context: Context,
        med: com.example.dosezy.data.model.Medicine,
        date: java.time.LocalDate = java.time.LocalDate.now()
    ): String {
        val activeDosage = med.resolveDisplayPhase(date)?.dosage ?: med.dosage
        val dosagePart = if (activeDosage > 0 && med.dosageUnit != DosageUnit.NONE) {
            formatLocalizedDosageDisplay(context, activeDosage, med.dosageUnit)
        } else {
            ""
        }
        val formPart = med.medicationForm?.getLocalizedName(context)?.takeIf { it.isNotBlank() }
        return formatDosageWithForm(dosagePart, formPart)
    }

    /**
     * Formats inventory stock numbers so integer stocks display without decimals ("30", "15")
     * and fractional stock balances retain exact single decimal precision ("29.5", "14.5").
     */
    fun formatStockQuantity(stock: Double?): String {
        if (stock == null || stock.isNaN() || stock.isInfinite()) return ""
        return formatDecimalClean(stock)
    }

    /**
     * Resolves the appropriate localized display unit for inventory stock quantities (#129).
     * When medication dosage is measured in chemical strength (MG, MCG, MEQ), inventory stock counts
     * discrete physical units (e.g. tablets/pills in the prescription bottle), so R.string.unit_units ("units")
     * is returned instead of displaying raw milligram strength as inventory stock.
     * For drop formulations (DROP / PillShape.DROPS), ML, SPRAY, and discrete physical formulations (TABLET, CAPSULE, etc.),
     * returns their respective localized unit names matching stock deduction counts.
     */
    fun formatStockUnit(context: Context, unit: DosageUnit, @Suppress("UNUSED_PARAMETER") shape: PillShape, quantity: Double = 1.0): String {
        // Guard: Keep stock display unit aligned with getStockDeductionAmount() so drops/mL stock is never mislabeled as bottles (#BUG-DROPS-STOCK-UNIT)
        // Guard: Use unit_units for chemical strength to prevent displaying stock as "30 mg" instead of "30 units" (#129)
        return when (unit) {
            DosageUnit.MG, DosageUnit.MCG, DosageUnit.MEQ, DosageUnit.G, DosageUnit.IU, DosageUnit.NONE -> {
                context.getString(R.string.unit_units)
            }
            else -> unit.getLocalizedName(context, isPlural = quantity > 1.0)
        }
    }

    /**
     * Composable helper resolving the appropriate localized display unit for inventory stock quantities (#129).
     */
    @Composable
    fun formatLocalizedStockUnit(unit: DosageUnit, @Suppress("UNUSED_PARAMETER") shape: PillShape, quantity: Double = 1.0): String {
        // Guard: Keep composable stock unit aligned with formatStockUnit and getStockDeductionAmount() (#BUG-DROPS-STOCK-UNIT)
        return when (unit) {
            DosageUnit.MG, DosageUnit.MCG, DosageUnit.MEQ, DosageUnit.G, DosageUnit.IU, DosageUnit.NONE -> {
                stringResource(R.string.unit_units)
            }
            else -> unit.getLocalizedName(isPlural = quantity > 1.0)
        }
    }

    /**
     * Resolves the appropriate localized display unit for pharmacy refill order quantities (#129).
     */
    fun formatOrderUnit(context: Context, unit: DosageUnit, shape: PillShape, quantity: Int = 1): String {
        val isBottle = isBottleOrderContainer(unit, shape)
        return if (isBottle) {
            if (quantity > 1) context.getString(R.string.unit_bottles) else context.getString(R.string.unit_bottle)
        } else when (unit) {
            DosageUnit.MG, DosageUnit.MCG, DosageUnit.MEQ, DosageUnit.G, DosageUnit.IU, DosageUnit.NONE -> {
                context.getString(R.string.unit_units)
            }
            else -> unit.getLocalizedName(context, isPlural = quantity > 1)
        }
    }

    // Guard: Restrict bottle container wording to DROP or NONE+DROPS, matching Medicine.calculateRefillQuantity so IU/MG/ML drops report doses/units rather than bottles
    fun isBottleOrderContainer(unit: DosageUnit, shape: PillShape): Boolean =
        unit == DosageUnit.DROP || (unit == DosageUnit.NONE && shape == PillShape.DROPS)

    fun isSprayOrderContainer(unit: DosageUnit, shape: PillShape): Boolean =
        unit == DosageUnit.SPRAY || (unit != DosageUnit.DROP && shape == PillShape.SPRAY)

    @Composable
    fun formatPharmacyRowContainerSuffix(unit: DosageUnit, shape: PillShape, quantity: Int): String = when {
        isBottleOrderContainer(unit, shape) ->
            if (quantity > 1) " ${stringResource(R.string.unit_bottles)}" else " ${stringResource(R.string.unit_bottle)}"
        isSprayOrderContainer(unit, shape) ->
            if (quantity > 1) " ${stringResource(R.string.unit_sprays)}" else " ${stringResource(R.string.unit_spray)}"
        else -> ""
    }

    /**
     * Composable helper resolving the appropriate localized display unit for pharmacy refill order quantities (#129).
     */
    @Composable
    fun formatLocalizedOrderUnit(unit: DosageUnit, shape: PillShape, quantity: Int = 1): String {
        val isBottle = unit == DosageUnit.DROP || (unit != DosageUnit.SPRAY && shape == PillShape.DROPS)
        return if (isBottle) {
            if (quantity > 1) stringResource(R.string.unit_bottles) else stringResource(R.string.unit_bottle)
        } else when (unit) {
            DosageUnit.MG, DosageUnit.MCG, DosageUnit.MEQ, DosageUnit.G, DosageUnit.IU, DosageUnit.NONE -> {
                stringResource(R.string.unit_units)
            }
            else -> unit.getLocalizedName(isPlural = quantity > 1)
        }
    }

    // Guard: Round to 2 decimals and strip all trailing zeros/decimals cleanly; sanitize negative zero and naked minus (#BUG-DOSAGE-FLOAT-SANITIZATION)
    private fun formatDecimalClean(value: Double): String {
        if (value.isNaN() || value.isInfinite()) return "0"
        val normalized = if (value in -0.005..0.0) 0.0 else value
        val rounded = Math.round(normalized * 100.0) / 100.0
        val finalVal = if (rounded == -0.0) 0.0 else rounded
        return if (finalVal % 1.0 == 0.0) {
            finalVal.toLong().toString()
        } else {
            val formatted = String.format(Locale.US, "%.2f", finalVal)
                .trimEnd('0')
                .trimEnd('.')
            if (formatted == "-" || formatted == "-0" || formatted.isEmpty()) "0" else formatted
        }
    }

    private fun getUnitAbbreviation(unit: DosageUnit, quantity: Double = 1.0): String {
        val isPlural = quantity > 1.0
        return when (unit) {
            DosageUnit.MG -> "mg"
            DosageUnit.MCG -> "mcg"
            DosageUnit.G -> "g"
            DosageUnit.IU -> "IU"
            DosageUnit.NONE -> ""
            DosageUnit.ML -> "mL"
            DosageUnit.MEQ -> "mEq"
            DosageUnit.DROP -> if (isPlural) "drops" else "drop"
            DosageUnit.TABLET -> if (isPlural) "tablets" else "tablet"
            DosageUnit.CAPSULE -> if (isPlural) "capsules" else "capsule"
            DosageUnit.PUFF -> if (isPlural) "puffs" else "puff"
            DosageUnit.AMPULE -> if (isPlural) "ampules" else "ampule"
            DosageUnit.SPRAY -> if (isPlural) "sprays" else "spray"
            DosageUnit.SACHET -> if (isPlural) "sachets" else "sachet"
            DosageUnit.SCOOP -> if (isPlural) "scoops" else "scoop"
        }
    }

    /**
     * Normalizes note capitalization so initial letters are sentence-cased (e.g. "take with water" -> "Take with water") (#F15).
     */
    fun normalizeNoteCapitalization(note: String?): String? {
        if (note.isNullOrBlank()) return null
        val trimmed = note.trim()
        return trimmed.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
    }

    // Guard: Canonical English audit token matches ScheduleRepository/regex strippers across all 12 app locales (#BUG-RETRO-TAG-LOCALE)
    const val CANONICAL_RETROSPECTIVE_TAG = "[Logged retrospectively]"

    private val PARTIAL_STOCK_REGEX = Regex("\\[Partial Stock: Took ([0-9]+(?:\\.[0-9]+)?) of ([0-9]+(?:\\.[0-9]+)?)\\]")

    // Guard: Strip canonical [Logged retrospectively] plus all 11 historical localized translations saved by prior app versions (#BUG-RETRO-TAG-LOCALE)
    private val RETROSPECTIVE_TAG_REGEX = Regex(
        listOf(
            CANONICAL_RETROSPECTIVE_TAG,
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
        ).joinToString("|") { Regex.escape(it) }
    )

    fun findRetrospectiveTag(doseNotes: String?): String? =
        doseNotes?.let { RETROSPECTIVE_TAG_REGEX.find(it)?.value }

    fun stripRetrospectiveTags(doseNotes: String): String =
        doseNotes.replace(RETROSPECTIVE_TAG_REGEX, "")

    /**
     * Formats dose notes for human-readable UI display.
     * Replaces automated bracketed tags such as "[Partial Stock: Took 2 of 5]" with clean phrasing ("Took 2 of 5"),
     * strips internal audit tags such as "[Logged retrospectively]" (including legacy localized tags), and normalizes note capitalization (#F15).
     */
    fun formatDoseNoteForDisplay(doseNotes: String?): String? {
        if (doseNotes.isNullOrBlank()) return null

        val partialMatch = PARTIAL_STOCK_REGEX.find(doseNotes)

        val rawUserNotes = stripRetrospectiveTags(doseNotes)
            .replace(PARTIAL_STOCK_REGEX, "")
            .trim(' ', '|', '-')
            .ifBlank { null }

        val userNotes = normalizeNoteCapitalization(rawUserNotes)

        val formattedPartial = partialMatch?.let {
            val took = it.groupValues[1]
            val total = it.groupValues[2]
            "Took $took of $total"
        }

        return when {
            formattedPartial != null && userNotes != null -> "$userNotes • $formattedPartial"
            formattedPartial != null -> formattedPartial
            else -> userNotes
        }
    }

    /**
     * Extracts user-authored notes by stripping automated system tags such as partial stock and retrospective logging.
     * Useful when pre-populating note editing dialogs.
     */
    fun extractUserNote(doseNotes: String?): String {
        if (doseNotes.isNullOrBlank()) return ""
        return stripRetrospectiveTags(doseNotes)
            .replace(PARTIAL_STOCK_REGEX, "")
            .trim(' ', '|', '-')
    }
}
