/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.components.form

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.saveable.Saver
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.MedicationPhase
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.findFirstPhaseOverlapPair
import com.example.dosezy.data.model.findOverlappingPhaseIndices
import com.example.dosezy.data.model.normalizeArabicDigits
import com.example.dosezy.ui.components.MedicineFormValidationResult
import com.example.dosezy.ui.components.validateMedicineForm
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import java.util.UUID

/**
 * Mutable UI draft for one chronological regimen phase inside Add/Edit Medicine Step 2 (#132).
 */
@Immutable
data class PhaseFormDraft(
    val phaseId: String = UUID.randomUUID().toString(),
    val isFiniteCourse: Boolean = true,
    val startDate: LocalDate = LocalDate.now(),
    val durationDaysText: String = "7",
    val existingEndDate: LocalDate? = null,
    val selectedFrequency: FrequencyPattern = FrequencyPattern.DAILY,
    val intervalHoursText: String = "4",
    val intervalDaysText: String = "2",
    val intervalWeeksText: String = "2",
    val selectedDaysOfWeek: List<Int> = emptyList(),
    val selectedDaysOfMonth: List<Int> = emptyList(),
    val isRollingInterval: Boolean = false,
    val cycleActiveDaysText: String = "21",
    val cycleRestDaysText: String = "7",
    val asNeededIntervalHoursText: String = "",
    val asNeededNotifyEligible: Boolean = true,
    val selectedDosePreset: String = "1x",
    val scheduledTimesList: List<LocalTime> = listOf(LocalTime.of(8, 0)),
    val weekendScheduledTimesList: List<LocalTime> = emptyList(),
    val hasDifferentDosages: Boolean = false,
    val perTimeDosages: Map<String, String> = emptyMap(),
    val hasDayOfWeekDosages: Boolean = false,
    val perDayDosages: Map<String, String> = emptyMap(),
    val dosage: String = "1"
) {
    fun resolvedEndDate(): LocalDate? {
        if (!isFiniteCourse) return null
        val daysInt = durationDaysText.normalizeArabicDigits().toIntOrNull()?.takeIf { it > 0 }
        return if (daysInt != null) {
            startDate.plusDays((daysInt - 1).toLong())
        } else {
            existingEndDate?.takeIf { !startDate.isAfter(it) }
        }
    }

    fun toMedicationPhase(phaseNumber: Int, dosageUnit: DosageUnit = DosageUnit.MG): MedicationPhase {
        val cleanTimes = when (selectedFrequency) {
            FrequencyPattern.AS_NEEDED -> emptyList()
            FrequencyPattern.EVERY_X_HOURS -> scheduledTimesList.take(1)
            else -> scheduledTimesList
        }
        val cleanWeekendTimes = if (selectedFrequency == FrequencyPattern.AS_NEEDED || selectedFrequency == FrequencyPattern.EVERY_X_HOURS) {
            null
        } else {
            weekendScheduledTimesList.takeIf { it.isNotEmpty() }
        }
        val allDistinctTimes = (cleanTimes + cleanWeekendTimes.orEmpty()).distinct()
        val isNoSpecificDosage = dosageUnit == DosageUnit.NONE
        // Guard: Force base dosage to 0.0 and omit customDosages when DosageUnit.NONE so residual FormState overrides do not leak (#189)
        val baseDose = if (isNoSpecificDosage) {
            0.0
        } else {
            resolveEffectiveBaseDose(
                dosageText = dosage,
                selectedFrequency = selectedFrequency,
                hasDifferentDosages = hasDifferentDosages,
                scheduledTimesList = allDistinctTimes,
                perTimeDosages = perTimeDosages
            )
        }
        val mergedCustomDosages = if (isNoSpecificDosage) {
            null
        } else {
            buildMergedCustomDosagesMap(
                selectedFrequency = selectedFrequency,
                hasDifferentDosages = hasDifferentDosages,
                scheduledTimesList = allDistinctTimes,
                perTimeDosages = perTimeDosages,
                hasDayOfWeekDosages = hasDayOfWeekDosages,
                perDayDosages = perDayDosages,
                selectedDaysOfWeek = selectedDaysOfWeek,
                dosageText = dosage,
                baseDose = baseDose
            )
        }
        val durationInt = if (isFiniteCourse) durationDaysText.normalizeArabicDigits().toIntOrNull()?.takeIf { it > 0 } else null
        val parsedIntervalMinutes = if (selectedFrequency == FrequencyPattern.EVERY_X_HOURS) {
            com.example.dosezy.ui.components.parseIntervalHoursToMinutes(intervalHoursText)
        } else null
        return MedicationPhase(
            phaseId = phaseId,
            phaseNumber = phaseNumber,
            startDate = startDate,
            endDate = resolvedEndDate(),
            durationDays = durationInt,
            frequency = Frequency(
                pattern = selectedFrequency,
                daysPerWeek = if (selectedFrequency == FrequencyPattern.WEEKLY || selectedFrequency == FrequencyPattern.CUSTOM) selectedDaysOfWeek.size else null,
                daysPerMonth = if (selectedFrequency == FrequencyPattern.MONTHLY) selectedDaysOfMonth.size else null,
                selectedDaysOfWeek = if (selectedFrequency == FrequencyPattern.WEEKLY || selectedFrequency == FrequencyPattern.CUSTOM) selectedDaysOfWeek else null,
                selectedDaysOfMonth = if (selectedFrequency == FrequencyPattern.MONTHLY) selectedDaysOfMonth else null,
                intervalHours = parsedIntervalMinutes?.takeIf { it % 60 == 0 }?.let { it / 60 },
                intervalMinutes = parsedIntervalMinutes,
                intervalDays = if (selectedFrequency == FrequencyPattern.EVERY_X_DAYS) intervalDaysText.normalizeArabicDigits().toIntOrNull() else null,
                intervalWeeks = if (selectedFrequency == FrequencyPattern.CUSTOM) (intervalWeeksText.normalizeArabicDigits().toIntOrNull() ?: 1).coerceAtLeast(1) else null,
                // Guard: Restrict EVERY_X_DAYS rolling intervals to single-dose-per-day regimens
                isRollingInterval = isRollingInterval && (
                    selectedFrequency == FrequencyPattern.DAILY ||
                        selectedFrequency == FrequencyPattern.EVERY_X_HOURS ||
                        (selectedFrequency == FrequencyPattern.EVERY_X_DAYS && cleanTimes.size <= 1)
                    ),
                cycleActiveDays = if (selectedFrequency == FrequencyPattern.CYCLICAL) (cycleActiveDaysText.normalizeArabicDigits().toIntOrNull() ?: 21).coerceAtLeast(1) else null,
                cycleRestDays = if (selectedFrequency == FrequencyPattern.CYCLICAL) (cycleRestDaysText.normalizeArabicDigits().toIntOrNull() ?: 7).coerceAtLeast(0) else null,
                asNeededIntervalHours = if (selectedFrequency == FrequencyPattern.AS_NEEDED) asNeededIntervalHoursText.normalizeArabicDigits().toIntOrNull() else null,
                asNeededNotifyEligible = if (selectedFrequency == FrequencyPattern.AS_NEEDED) asNeededNotifyEligible else true
            ),
            scheduledTimes = cleanTimes,
            timesPerDay = if (selectedFrequency == FrequencyPattern.AS_NEEDED) 0 else cleanTimes.size,
            dosage = baseDose,
            customDosages = mergedCustomDosages,
            weekendScheduledTimes = cleanWeekendTimes
        )
    }

    companion object {
        val ListSaver: Saver<List<PhaseFormDraft>, String> = Saver(
            save = { list ->
                val arr = JSONArray()
                list.forEach { d ->
                    val obj = JSONObject()
                    obj.put("phaseId", d.phaseId)
                    obj.put("isFiniteCourse", d.isFiniteCourse)
                    obj.put("startDate", d.startDate.toString())
                    obj.put("durationDaysText", d.durationDaysText)
                    d.existingEndDate?.let { obj.put("existingEndDate", it.toString()) }
                    obj.put("selectedFrequency", d.selectedFrequency.name)
                    obj.put("intervalHoursText", d.intervalHoursText)
                    obj.put("intervalDaysText", d.intervalDaysText)
                    obj.put("intervalWeeksText", d.intervalWeeksText)
                    obj.put("selectedDaysOfWeek", JSONArray(d.selectedDaysOfWeek))
                    obj.put("selectedDaysOfMonth", JSONArray(d.selectedDaysOfMonth))
                    obj.put("isRollingInterval", d.isRollingInterval)
                    obj.put("cycleActiveDaysText", d.cycleActiveDaysText)
                    obj.put("cycleRestDaysText", d.cycleRestDaysText)
                    obj.put("asNeededIntervalHoursText", d.asNeededIntervalHoursText)
                    obj.put("asNeededNotifyEligible", d.asNeededNotifyEligible)
                    obj.put("selectedDosePreset", d.selectedDosePreset)
                    obj.put("scheduledTimesList", JSONArray(d.scheduledTimesList.map { it.toString() }))
                    obj.put("weekendScheduledTimesList", JSONArray(d.weekendScheduledTimesList.map { it.toString() }))
                    obj.put("hasDifferentDosages", d.hasDifferentDosages)
                    obj.put("perTimeDosages", JSONObject(d.perTimeDosages))
                    obj.put("hasDayOfWeekDosages", d.hasDayOfWeekDosages)
                    obj.put("perDayDosages", JSONObject(d.perDayDosages))
                    obj.put("dosage", d.dosage)
                    arr.put(obj)
                }
                arr.toString()
            },
            restore = { raw ->
                runCatching {
                    val arr = JSONArray(raw)
                    (0 until arr.length()).mapNotNull { i ->
                        val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                        val startDate = runCatching { LocalDate.parse(obj.optString("startDate", "")) }.getOrNull() ?: LocalDate.now()
                        val existingEnd = obj.optString("existingEndDate", "").takeIf { it.isNotBlank() }?.let {
                            runCatching { LocalDate.parse(it) }.getOrNull()
                        }
                        val freq = runCatching { FrequencyPattern.valueOf(obj.optString("selectedFrequency", "DAILY")) }.getOrDefault(FrequencyPattern.DAILY)
                        val dowArr = obj.optJSONArray("selectedDaysOfWeek")
                        val dowList = if (dowArr != null) (0 until dowArr.length()).map { dowArr.getInt(it) } else emptyList()
                        val domArr = obj.optJSONArray("selectedDaysOfMonth")
                        val domList = if (domArr != null) (0 until domArr.length()).map { domArr.getInt(it) } else emptyList()
                        val timesArr = obj.optJSONArray("scheduledTimesList")
                        val timesList = if (timesArr != null) {
                            (0 until timesArr.length()).mapNotNull { runCatching { LocalTime.parse(timesArr.getString(it)) }.getOrNull() }
                        } else listOf(LocalTime.of(8, 0))
                        val weekendTimesArr = obj.optJSONArray("weekendScheduledTimesList")
                        val weekendTimesList = if (weekendTimesArr != null) {
                            (0 until weekendTimesArr.length()).mapNotNull { runCatching { LocalTime.parse(weekendTimesArr.getString(it)) }.getOrNull() }
                        } else emptyList()
                        val perTimeObj = obj.optJSONObject("perTimeDosages")
                        val perTimeMap = mutableMapOf<String, String>()
                        perTimeObj?.keys()?.forEach { k -> perTimeMap[k] = perTimeObj.optString(k, "") }
                        val perDayObj = obj.optJSONObject("perDayDosages")
                        val perDayMap = mutableMapOf<String, String>()
                        perDayObj?.keys()?.forEach { k -> perDayMap[k] = perDayObj.optString(k, "") }
                        PhaseFormDraft(
                            phaseId = obj.optString("phaseId", UUID.randomUUID().toString()),
                            isFiniteCourse = obj.optBoolean("isFiniteCourse", true),
                            startDate = startDate,
                            durationDaysText = obj.optString("durationDaysText", "7"),
                            existingEndDate = existingEnd,
                            selectedFrequency = freq,
                            intervalHoursText = obj.optString("intervalHoursText", "4"),
                            intervalDaysText = obj.optString("intervalDaysText", "2"),
                            intervalWeeksText = obj.optString("intervalWeeksText", "2"),
                            selectedDaysOfWeek = dowList,
                            selectedDaysOfMonth = domList,
                            isRollingInterval = obj.optBoolean("isRollingInterval", false),
                            cycleActiveDaysText = obj.optString("cycleActiveDaysText", "21"),
                            cycleRestDaysText = obj.optString("cycleRestDaysText", "7"),
                            asNeededIntervalHoursText = obj.optString("asNeededIntervalHoursText", ""),
                            asNeededNotifyEligible = obj.optBoolean("asNeededNotifyEligible", true),
                            selectedDosePreset = obj.optString("selectedDosePreset", "1x"),
                            scheduledTimesList = timesList.ifEmpty { listOf(LocalTime.of(8, 0)) },
                            weekendScheduledTimesList = weekendTimesList,
                            hasDifferentDosages = obj.optBoolean("hasDifferentDosages", false),
                            perTimeDosages = perTimeMap,
                            hasDayOfWeekDosages = obj.optBoolean("hasDayOfWeekDosages", false),
                            perDayDosages = perDayMap,
                            dosage = obj.optString("dosage", "1")
                        )
                    }
                }.getOrDefault(emptyList())
            }
        )
    }
}

data class MultiPhaseValidationResult(
    val isAllValid: Boolean,
    val perPhaseValidations: List<MedicineFormValidationResult>,
    val overlappingPhaseIndices: Set<Int>,
    val invalidPhaseIndices: Set<Int>,
    val firstOverlapPair: Pair<Int, Int>?,
    val firstInvalidPhaseIndex: Int?
)

/**
 * Normalizes legacy unpadded time keys (e.g. "8:00", "8:00:00", or Arabic digits) into canonical "HH:mm"
 * so DosageInputSection lookups match Phase/Medicine customDosages maps (#BUG-LEGACY-TIME-KEY-PADDING).
 */
fun normalizeCustomDosageTimeKey(rawKey: String): String {
    val ascii = rawKey.normalizeArabicDigits().trim()
    val parts = ascii.split(":")
    val hour = parts.getOrNull(0)?.toIntOrNull()
    val minute = parts.getOrNull(1)?.toIntOrNull()
    return if (hour in 0..23 && minute in 0..59) {
        String.format(Locale.US, "%02d:%02d", hour, minute)
    } else {
        ascii
    }
}

fun MedicationPhase.toDraft(): PhaseFormDraft {
    val allCustom = customDosages.orEmpty()
    val dowCustom = allCustom.filterKeys { it.startsWith(Medicine.DOW_KEY_PREFIX) }
    val timeCustom = allCustom.filterKeys { !it.startsWith(Medicine.DOW_KEY_PREFIX) }
    val resolvedDays = durationDays?.takeIf { it > 0 }?.toString() ?: endDate?.let { end ->
        (java.time.temporal.ChronoUnit.DAYS.between(startDate, end).toInt() + 1).takeIf { it > 0 }?.toString()
    } ?: ""
    // Guard: Preserve empty string when dosage <= 0.0 (DosageUnit.NONE) instead of seeding invalid "0"
    val fmtDosage = if (dosage > 0.0) {
        if (dosage % 1.0 == 0.0) dosage.toLong().toString() else dosage.toString()
    } else ""
    return PhaseFormDraft(
        phaseId = phaseId,
        isFiniteCourse = durationDays != null || endDate != null,
        startDate = startDate,
        durationDaysText = resolvedDays,
        existingEndDate = endDate,
        selectedFrequency = frequency.pattern,
        intervalHoursText = if (frequency.pattern == FrequencyPattern.EVERY_X_HOURS && (frequency.intervalMinutes != null || frequency.intervalHours != null)) {
            frequency.formatIntervalHoursDisplay()
        } else {
            frequency.intervalHours?.toString() ?: "4"
        },
        intervalDaysText = frequency.intervalDays?.toString() ?: "2",
        intervalWeeksText = frequency.intervalWeeks?.toString() ?: "2",
        selectedDaysOfWeek = frequency.selectedDaysOfWeek ?: emptyList(),
        selectedDaysOfMonth = frequency.selectedDaysOfMonth ?: emptyList(),
        isRollingInterval = frequency.isRollingInterval,
        cycleActiveDaysText = frequency.cycleActiveDays?.toString() ?: "21",
        cycleRestDaysText = frequency.cycleRestDays?.toString() ?: "7",
        asNeededIntervalHoursText = frequency.asNeededIntervalHours?.toString() ?: "",
        asNeededNotifyEligible = frequency.asNeededNotifyEligible,
        selectedDosePreset = when (scheduledTimes.size) {
            1 -> "1x"
            2 -> "2x"
            3 -> "3x"
            4 -> "4x"
            else -> "Custom"
        },
        scheduledTimesList = scheduledTimes.ifEmpty { listOf(LocalTime.of(8, 0)) },
        weekendScheduledTimesList = weekendScheduledTimes.orEmpty(),
        hasDifferentDosages = timeCustom.isNotEmpty(),
        perTimeDosages = timeCustom.entries.associate { (k, v) ->
            normalizeCustomDosageTimeKey(k) to (if (v % 1 == 0.0) v.toInt().toString() else v.toString())
        },
        hasDayOfWeekDosages = dowCustom.isNotEmpty(),
        perDayDosages = dowCustom.entries.mapNotNull { (k, v) ->
            val dayKey = k.removePrefix(Medicine.DOW_KEY_PREFIX).trim()
            if (dayKey.toIntOrNull() in 1..7) {
                dayKey to (if (v % 1 == 0.0) v.toInt().toString() else v.toString())
            } else null
        }.toMap(),
        dosage = fmtDosage
    )
}

/**
 * Ensures only the final phase in a multi-phase regimen can remain ongoing; all preceding phases
 * must be finite so subsequent chronological phases do not collide with LocalDate.MAX.
 */
fun normalizeMultiPhaseOngoingFlags(phases: List<PhaseFormDraft>): List<PhaseFormDraft> {
    if (phases.size <= 1) return phases
    var changed = false
    val lastIdx = phases.lastIndex
    val normalized = phases.mapIndexed { index, phase ->
        if (index < lastIdx && !phase.isFiniteCourse) {
            changed = true
            val fallbackDuration = phase.durationDaysText.normalizeArabicDigits().toIntOrNull()?.takeIf { it > 0 } ?: 7
            phase.copy(
                isFiniteCourse = true,
                durationDaysText = fallbackDuration.toString()
            )
        } else {
            phase
        }
    }
    return if (changed) normalized else phases
}

/**
 * Adds a new chronological phase starting immediately after the last phase ends.
 * If the preceding phase is ongoing without a duration, defaults it to a 7-day finite phase so phases do not collide on creation.
 */
fun appendChainedPhaseDraft(existingPhases: List<PhaseFormDraft>): List<PhaseFormDraft> {
    if (existingPhases.isEmpty()) return listOf(PhaseFormDraft())
    val updated = normalizeMultiPhaseOngoingFlags(existingPhases).toMutableList()
    val lastIdx = updated.lastIndex
    var last = updated[lastIdx]
    if (!last.isFiniteCourse || last.resolvedEndDate() == null) {
        val fallbackDuration = last.durationDaysText.normalizeArabicDigits().toIntOrNull()?.takeIf { it > 0 } ?: 7
        last = last.copy(isFiniteCourse = true, durationDaysText = fallbackDuration.toString())
        updated[lastIdx] = last
    }
    val nextStart = last.resolvedEndDate()?.plusDays(1) ?: last.startDate.plusDays(7)
    val nextDraft = PhaseFormDraft(
        phaseId = UUID.randomUUID().toString(),
        isFiniteCourse = true,
        startDate = nextStart,
        durationDaysText = last.durationDaysText.ifBlank { "7" },
        selectedFrequency = if (last.selectedFrequency == FrequencyPattern.AS_NEEDED) FrequencyPattern.DAILY else last.selectedFrequency,
        selectedDaysOfWeek = last.selectedDaysOfWeek,
        selectedDaysOfMonth = last.selectedDaysOfMonth,
        intervalHoursText = last.intervalHoursText,
        intervalDaysText = last.intervalDaysText,
        intervalWeeksText = last.intervalWeeksText,
        cycleActiveDaysText = last.cycleActiveDaysText,
        cycleRestDaysText = last.cycleRestDaysText,
        selectedDosePreset = last.selectedDosePreset,
        scheduledTimesList = last.scheduledTimesList,
        weekendScheduledTimesList = last.weekendScheduledTimesList,
        dosage = last.dosage.ifBlank { "1" }
    )
    updated.add(nextDraft)
    return updated
}

fun validateMultiPhaseForm(
    medicationName: String,
    phases: List<PhaseFormDraft>,
    selectedDosageUnit: com.example.dosezy.data.model.DosageUnit = com.example.dosezy.data.model.DosageUnit.MG
): MultiPhaseValidationResult {
    if (phases.isEmpty()) {
        return MultiPhaseValidationResult(
            isAllValid = false,
            perPhaseValidations = emptyList(),
            overlappingPhaseIndices = emptySet(),
            invalidPhaseIndices = emptySet(),
            firstOverlapPair = null,
            firstInvalidPhaseIndex = null
        )
    }
    val perPhaseValidations = phases.map { p ->
        val allTimesForPhase = (p.scheduledTimesList + p.weekendScheduledTimesList).distinct()
        validateMedicineForm(
            medicationName = medicationName.ifBlank { "Placeholder" },
            dosage = p.dosage,
            hasDifferentDosages = p.hasDifferentDosages,
            scheduledTimesList = allTimesForPhase,
            perTimeDosages = p.perTimeDosages,
            selectedFrequency = p.selectedFrequency,
            selectedDaysOfWeek = p.selectedDaysOfWeek,
            selectedDaysOfMonth = p.selectedDaysOfMonth,
            intervalWeeksText = p.intervalWeeksText,
            isFiniteCourse = p.isFiniteCourse,
            durationDaysText = p.durationDaysText,
            // Guard: Require explicit positive durationDaysText for finite phases so clearing duration on Edit cannot silently pass validation
            hasExistingEndDate = false,
            cycleActiveDaysText = p.cycleActiveDaysText,
            cycleRestDaysText = p.cycleRestDaysText,
            intervalHoursText = p.intervalHoursText,
            intervalDaysText = p.intervalDaysText,
            hasDayOfWeekDosages = p.hasDayOfWeekDosages,
            perDayDosages = p.perDayDosages,
            selectedDosageUnit = selectedDosageUnit
        )
    }

    val modelPhases = phases.mapIndexed { idx, p -> p.toMedicationPhase(idx + 1) }
    val overlappingIndices = findOverlappingPhaseIndices(modelPhases)
    val firstOverlap = findFirstPhaseOverlapPair(modelPhases)

    val invalidFieldIndices = perPhaseValidations.mapIndexedNotNull { idx, res ->
        val distinctPhaseTimes = (phases[idx].scheduledTimesList + phases[idx].weekendScheduledTimesList).distinct()
        val slotErr = phases[idx].hasDifferentDosages && distinctPhaseTimes.size > 1 && res.invalidTimeSlotKeys.isNotEmpty()
        val dayErr = phases[idx].hasDayOfWeekDosages && res.invalidDayKeys.isNotEmpty()
        if (!res.isDosageValid || !res.isFrequencyValid || !res.isFiniteDurationValid || slotErr || dayErr) idx else null
    }.toSet()

    val firstInvalid = invalidFieldIndices.minOrNull() ?: firstOverlap?.second
    return MultiPhaseValidationResult(
        isAllValid = invalidFieldIndices.isEmpty() && overlappingIndices.isEmpty(),
        perPhaseValidations = perPhaseValidations,
        overlappingPhaseIndices = overlappingIndices,
        invalidPhaseIndices = invalidFieldIndices,
        firstOverlapPair = firstOverlap,
        firstInvalidPhaseIndex = firstInvalid
    )
}

internal fun resolveEffectiveBaseDose(
    dosageText: String,
    selectedFrequency: FrequencyPattern,
    hasDifferentDosages: Boolean,
    scheduledTimesList: List<LocalTime>,
    perTimeDosages: Map<String, String>
): Double {
    return if (selectedFrequency != FrequencyPattern.AS_NEEDED && selectedFrequency != FrequencyPattern.EVERY_X_HOURS && hasDifferentDosages && scheduledTimesList.size > 1) {
        val firstKey = scheduledTimesList.firstOrNull()?.let { String.format(Locale.US, "%02d:%02d", it.hour, it.minute) }
        (firstKey?.let { perTimeDosages[it] })?.normalizeArabicDigits()?.toDoubleOrNull()
            ?: (dosageText.normalizeArabicDigits().toDoubleOrNull() ?: 0.0)
    } else {
        dosageText.normalizeArabicDigits().toDoubleOrNull() ?: 0.0
    }
}

internal fun buildMergedCustomDosagesMap(
    selectedFrequency: FrequencyPattern,
    hasDifferentDosages: Boolean,
    scheduledTimesList: List<LocalTime>,
    perTimeDosages: Map<String, String>,
    hasDayOfWeekDosages: Boolean,
    perDayDosages: Map<String, String>,
    selectedDaysOfWeek: List<Int>,
    dosageText: String,
    baseDose: Double
): Map<String, Double>? {
    if (selectedFrequency == FrequencyPattern.AS_NEEDED) return null
    val map = mutableMapOf<String, Double>()
    if (selectedFrequency != FrequencyPattern.EVERY_X_HOURS && hasDifferentDosages && scheduledTimesList.size > 1) {
        scheduledTimesList.forEach { t ->
            val key = String.format(Locale.US, "%02d:%02d", t.hour, t.minute)
            val entered = perTimeDosages[key]?.normalizeArabicDigits()?.toDoubleOrNull()
                ?: (if (dosageText.isNotBlank()) dosageText.normalizeArabicDigits().toDoubleOrNull() else null)
                ?: baseDose
            map[key] = entered
        }
    }
    if (hasDayOfWeekDosages) {
        val activeWeekdays = if (
            (selectedFrequency == FrequencyPattern.WEEKLY || selectedFrequency == FrequencyPattern.CUSTOM) &&
            selectedDaysOfWeek.isNotEmpty()
        ) {
            selectedDaysOfWeek.distinct().sorted()
        } else {
            (1..7).toList()
        }
        activeWeekdays.forEach { dayVal ->
            val dayDose = perDayDosages[dayVal.toString()]?.normalizeArabicDigits()?.toDoubleOrNull()
                ?: (if (dosageText.isNotBlank()) dosageText.normalizeArabicDigits().toDoubleOrNull() else null)
                ?: baseDose
            map[Medicine.dayOfWeekKey(dayVal)] = dayDose
        }
    }
    return if (map.isNotEmpty()) map else null
}

/**
 * Shared helper updating scheduledTimesList and perTimeDosages when the user picks or edits a reminder time slot.
 */
internal fun applyPickedTimeToSchedule(
    cleanTime: LocalTime,
    editingTimeIndex: Int?,
    scheduledTimesList: List<LocalTime>,
    perTimeDosages: Map<String, String>,
    dosageText: String,
    otherScheduleTimes: List<LocalTime> = emptyList()
): Pair<List<LocalTime>, Map<String, String>> {
    return if (editingTimeIndex != null && editingTimeIndex in scheduledTimesList.indices) {
        val oldTime = scheduledTimesList[editingTimeIndex]
        val oldKey = String.format(Locale.US, "%02d:%02d", oldTime.hour, oldTime.minute)
        val newKey = String.format(Locale.US, "%02d:%02d", cleanTime.hour, cleanTime.minute)
        val updatedDosages = if (oldKey != newKey) {
            val existingVal = perTimeDosages[oldKey] ?: (if (dosageText.isNotBlank()) dosageText else "")
            val updated = perTimeDosages.toMutableMap()
            // Guard: Only drop oldKey when the opposing weekday/weekend schedule no longer uses oldTime (#BUG-SHARED-SLOT-DOSAGE)
            if (oldTime !in otherScheduleTimes) {
                updated.remove(oldKey)
            }
            if (existingVal.isNotBlank() && !updated.containsKey(newKey)) {
                updated[newKey] = existingVal
            }
            updated
        } else {
            perTimeDosages
        }
        val mutable = scheduledTimesList.toMutableList()
        mutable[editingTimeIndex] = cleanTime
        Pair(mutable.sorted().distinct(), updatedDosages)
    } else if (!scheduledTimesList.contains(cleanTime)) {
        val newKey = String.format(Locale.US, "%02d:%02d", cleanTime.hour, cleanTime.minute)
        val updatedDosages = if (!perTimeDosages.containsKey(newKey) && dosageText.isNotBlank()) {
            perTimeDosages + (newKey to dosageText)
        } else {
            perTimeDosages
        }
        Pair((scheduledTimesList + cleanTime).sorted(), updatedDosages)
    } else {
        Pair(scheduledTimesList, perTimeDosages)
    }
}

internal data class MedicineScheduleSnapshot(
    val dosage: Double,
    val timesPerDay: Int,
    val frequency: Frequency,
    val scheduledTimes: List<LocalTime>,
    val weekendScheduledTimes: List<LocalTime>?,
    val startDate: LocalDate,
    val endDate: LocalDate?,
    val durationDays: Int?,
    val customDosages: Map<String, Double>?,
    val phases: List<MedicationPhase>?
)

internal fun buildMedicineScheduleSnapshot(
    isMultiPhase: Boolean,
    phases: List<PhaseFormDraft>,
    singlePhaseDraft: PhaseFormDraft,
    dosageUnit: DosageUnit = DosageUnit.MG
): MedicineScheduleSnapshot {
    if (isMultiPhase && phases.isNotEmpty()) {
        val modelPhases = phases.mapIndexed { idx, draft -> draft.toMedicationPhase(idx + 1, dosageUnit) }
        val first = modelPhases.first()
        val overallStart = modelPhases.minOf { it.startDate }
        val hasOpenEnded = modelPhases.any { it.effectiveEndDate() == null }
        val overallEnd = if (hasOpenEnded) null else modelPhases.maxOf { it.effectiveEndDate()!! }
        val overallDays = overallEnd?.let {
            (java.time.temporal.ChronoUnit.DAYS.between(overallStart, it).toInt() + 1).takeIf { d -> d > 0 }
        }
        return MedicineScheduleSnapshot(
            dosage = first.dosage,
            timesPerDay = first.timesPerDay,
            frequency = first.frequency,
            scheduledTimes = first.scheduledTimes,
            weekendScheduledTimes = first.weekendScheduledTimes,
            startDate = overallStart,
            endDate = overallEnd,
            durationDays = overallDays,
            customDosages = first.customDosages,
            phases = modelPhases
        )
    }
    val single = singlePhaseDraft.toMedicationPhase(1, dosageUnit)
    return MedicineScheduleSnapshot(
        dosage = single.dosage,
        timesPerDay = single.timesPerDay,
        frequency = single.frequency,
        scheduledTimes = single.scheduledTimes,
        weekendScheduledTimes = single.weekendScheduledTimes,
        startDate = single.startDate,
        endDate = single.endDate,
        durationDays = single.durationDays,
        customDosages = single.customDosages,
        phases = null
    )
}
