package com.example.dosezy.data.model

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverters
import com.example.dosezy.data.converters.Converters
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

@Entity(
    tableName = "medicines",
    foreignKeys = [
        ForeignKey(
            entity = User::class,
            parentColumns = ["userId"],
            childColumns = ["userId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = SharedStock::class,
            parentColumns = ["sharedStockId"],
            childColumns = ["sharedStockId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("userId"), Index("sharedStockId")]
)
@TypeConverters(Converters::class)
// Guard: Mark Immutable so Compose skips recomposing unchanged items in LazyColumn on slower devices
@androidx.compose.runtime.Immutable
data class Medicine(
    @PrimaryKey val medicineId: String,
    val userId: String, // Foreign key to User
    val medicationName: String,
    val dosage: Double,
    val dosageUnit: DosageUnit,
    val timesPerDay: Int,
    val frequency: Frequency,
    val scheduledTimes: List<LocalTime>, // Multiple times per day
    val imageUri: String? = null,
    val currentStock: Double? = null,
    val refillThreshold: Double? = null,
    val autoDeductOnTake: Boolean = true,
    val notes: String? = null,
    val pillShape: PillShape = PillShape.ROUND,
    val pillColor: String = "#1193D4",
    val startDate: LocalDate? = null,
    val endDate: LocalDate? = null,
    val durationDays: Int? = null,
    val isArchived: Boolean = false,
    val customDosages: Map<String, Double>? = null,
    // Guard: Per-medication reminder type override; null inherits user profile default (#111)
    val reminderType: ReminderType? = null,
    // Guard: Optional sequential multi-phase regimen definitions sharing this medicine's single stock pool (#132)
    val phases: List<MedicationPhase>? = null,
    // Guard: Optional medication form label (pill, tablet, capsule, gelcap, injection, inhalation, drops, etc.) (#189)
    val medicationForm: MedicationForm? = null,
    // Guard: Optional alternate scheduled times used on profile weekend days (#191)
    val weekendScheduledTimes: List<LocalTime>? = null,
    // Guard: Optional household shared stock pool ID so multiple profiles share one inventory counter (#161)
    val sharedStockId: String? = null
) {

    companion object {
        const val DOW_KEY_PREFIX = "DOW_"

        fun dayOfWeekKey(dayOfWeekValue: Int): String = "$DOW_KEY_PREFIX$dayOfWeekValue"

        fun dayOfWeekTimeKey(dayOfWeekValue: Int, time: LocalTime): String =
            String.format(java.util.Locale.US, "%s%d_%02d:%02d", DOW_KEY_PREFIX, dayOfWeekValue, time.hour, time.minute)
    }

    /**
     * Returns true when this medication defines a multi-phase regimen.
     */
    fun hasMultiPhaseRegimen(): Boolean = !phases.isNullOrEmpty()

    /**
     * Finds the active phase covering [date], or null if single-phase or date falls in a washout gap.
     */
    fun resolvePhaseForDate(date: LocalDate): MedicationPhase? {
        val phaseList = phases ?: return null
        return phaseList.firstOrNull { it.coversDate(date) }
    }

    /**
     * Resolves the currently relevant phase for UI display/sorting on [date]:
     * active phase covering [date], else earliest upcoming phase, else most recently ended phase.
     */
    fun resolveDisplayPhase(date: LocalDate = LocalDate.now()): MedicationPhase? {
        val phaseList = phases?.takeIf { it.isNotEmpty() } ?: return null
        return resolvePhaseForDate(date)
            ?: phaseList.filter { !date.isAfter(it.startDate) }.minByOrNull { it.startDate }
            ?: phaseList.maxByOrNull { it.startDate }
    }

    fun effectiveFrequency(date: LocalDate = LocalDate.now()): Frequency =
        resolveDisplayPhase(date)?.frequency ?: frequency

    fun effectiveTimesPerDay(date: LocalDate = LocalDate.now()): Int =
        resolveDisplayPhase(date)?.timesPerDay ?: timesPerDay

    fun effectiveScheduledTimes(date: LocalDate = LocalDate.now()): List<LocalTime> =
        resolveDisplayPhase(date)?.scheduledTimes ?: scheduledTimes

    fun effectiveScheduledTimesForDate(
        date: LocalDate,
        weekendDays: Set<java.time.DayOfWeek> = com.example.dosezy.utils.TimeFormatUtils.DEFAULT_WEEKEND_DAYS
    ): List<LocalTime> {
        val activePhase = resolveDisplayPhase(date)
        if (activePhase != null) {
            return activePhase.effectiveScheduledTimesForDate(date, weekendDays)
        }
        return if (
            frequency.pattern != FrequencyPattern.AS_NEEDED &&
            frequency.pattern != FrequencyPattern.EVERY_X_HOURS &&
            date.dayOfWeek in weekendDays &&
            !weekendScheduledTimes.isNullOrEmpty()
        ) {
            weekendScheduledTimes
        } else {
            scheduledTimes
        }
    }

    fun hasWeekendScheduledTimes(): Boolean {
        return !weekendScheduledTimes.isNullOrEmpty() ||
            phases?.any { !it.weekendScheduledTimes.isNullOrEmpty() } == true
    }

    // Guard: Evaluate active phase on date and enforce single-phase start/end course bounds so inactive PRN meds hide on Home (#BUG-PRN-DATE-BOUNDS)
    fun isAsNeededOnDate(date: LocalDate = LocalDate.now()): Boolean {
        if (phases.isNullOrEmpty()) {
            if (frequency.pattern != FrequencyPattern.AS_NEEDED) return false
            if (startDate != null && date.isBefore(startDate)) return false
            if (endDate != null && date.isAfter(endDate)) return false
            return true
        }
        return resolvePhaseForDate(date)?.frequency?.pattern == FrequencyPattern.AS_NEEDED
    }

    // Guard: Resolve display dosage via override -> full dateTime (phase + DOW) -> active display phase -> base/time fallback
    internal fun resolveDisplayDosage(
        time: LocalTime? = null,
        dosageOverride: Double? = null,
        dateTime: LocalDateTime? = null
    ): Double {
        if (dosageOverride != null) return dosageOverride
        if (dateTime != null) return getDosageForDateTime(dateTime)
        val activePhase = resolveDisplayPhase(LocalDate.now())
        return activePhase?.getDosageForTime(time) ?: getDosageForTime(time)
    }

    /**
     * Returns true when this medication has any day-of-week dosage overrides ("DOW_1".."DOW_7").
     */
    fun hasDayOfWeekDosages(): Boolean {
        return customDosages?.keys?.any { it.startsWith(DOW_KEY_PREFIX) } == true ||
            phases?.any { it.hasDayOfWeekDosages() } == true
    }

    /**
     * Resolves dosage for a specific scheduled date and time.
     * For multi-phase regimens, delegates to the phase covering that date first.
     * Precedence within a phase: "DOW_<day>_HH:mm" -> "DOW_<day>" -> "HH:mm" -> base dosage.
     */
    fun getDosageForDateTime(dateTime: LocalDateTime?): Double {
        if (dateTime == null) return dosage
        if (!phases.isNullOrEmpty()) {
            resolvePhaseForDate(dateTime.toLocalDate())?.let { phase ->
                return phase.getDosageForDateTime(dateTime)
            }
        }
        return resolveDateTimeDosageFromCustomMap(dosage, customDosages, dateTime)
    }

    /**
     * Resolves dosage for a specific scheduled time, falling back to base dosage.
     * Uses Locale.US to ensure time slot keys ("HH:mm") remain invariant across all system/app locales.
     */
    fun getDosageForTime(time: LocalTime?): Double {
        return resolveTimeDosageFromCustomMap(dosage, customDosages, time)
    }

    /**
     * Generates schedule entries for this medicine for a given date range.
     * Delegated to [com.example.dosezy.domain.ScheduleRecurrenceEngine] for clean domain separation.
     */
    @JvmOverloads
    @RequiresApi(Build.VERSION_CODES.O)
    fun generateScheduleEntries(
        startDateRange: LocalDate,
        days: Int = 30,
        weekendDays: Set<java.time.DayOfWeek> = com.example.dosezy.utils.TimeFormatUtils.DEFAULT_WEEKEND_DAYS
    ): List<ScheduleEntry> {
        return com.example.dosezy.domain.ScheduleRecurrenceEngine.generateScheduleEntries(this, startDateRange, days, weekendDays)
    }

    /**
     * Determines if the medicine should be taken on the given date based on frequency pattern.
     * Delegated to [com.example.dosezy.domain.ScheduleRecurrenceEngine].
     */
    @RequiresApi(Build.VERSION_CODES.O)
    internal fun shouldTakeOnDate(date: LocalDate): Boolean {
        return com.example.dosezy.domain.ScheduleRecurrenceEngine.shouldTakeOnDate(this, date)
    }

    /**
     * Gets a display string for the dosage (e.g., "100 mg", "½ tablet", "1½ tablets"), optionally for a specific scheduled time or override.
     */
    @JvmOverloads
    fun getDosageDisplay(
        time: LocalTime? = null,
        dosageOverride: Double? = null,
        dateTime: LocalDateTime? = null
    ): String {
        // Guard: Prefer override, then full dateTime (phase + DOW), then active phase display dosage (#123, #132)
        val targetDosage = resolveDisplayDosage(time, dosageOverride, dateTime)
        return com.example.dosezy.utils.DosageFormatUtils.formatDosageDisplay(targetDosage, dosageUnit)
    }

    /**
     * Gets a display string for the frequency (e.g., "Daily", "3 times per week"), honoring active phase on [date].
     */
    @JvmOverloads
    fun getFrequencyDisplay(date: LocalDate = LocalDate.now()): String {
        val targetFreq = effectiveFrequency(date)
        val targetTimesPerDay = effectiveTimesPerDay(date)
        val base = when (targetFreq.pattern) {
            FrequencyPattern.DAILY -> if (targetTimesPerDay > 1) "${targetTimesPerDay}x Daily" else "Daily"
            FrequencyPattern.AS_NEEDED -> {
                val interval = targetFreq.asNeededIntervalHours
                if (interval != null && interval > 0) {
                    "As Needed (min $interval hrs)"
                } else {
                    "As Needed (PRN)"
                }
            }
            FrequencyPattern.CYCLICAL -> {
                val active = targetFreq.cycleActiveDays ?: 21
                val rest = targetFreq.cycleRestDays ?: 7
                "Cycle ($active on, $rest off)"
            }
            FrequencyPattern.EVERY_X_HOURS -> "Every ${targetFreq.formatIntervalHoursDisplay()} Hours"
            FrequencyPattern.EVERY_X_DAYS -> "Every ${targetFreq.intervalDays ?: 2} Days"
            FrequencyPattern.WEEKLY -> {
                val days = targetFreq.selectedDaysOfWeek?.takeIf { it.isNotEmpty() }?.size ?: targetFreq.daysPerWeek ?: 7
                "$days times per week"
            }
            FrequencyPattern.MONTHLY -> {
                val days = targetFreq.selectedDaysOfMonth?.takeIf { it.isNotEmpty() }?.size ?: targetFreq.daysPerMonth ?: 30
                "$days times per month"
            }
            FrequencyPattern.CUSTOM -> {
                val interval = targetFreq.intervalWeeks ?: 1
                val days = targetFreq.selectedDaysOfWeek
                val dayNames = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
                if (interval > 1 && !days.isNullOrEmpty()) {
                    val formattedDays = days.sorted().mapNotNull { dayVal ->
                        if (dayVal in 1..7) dayNames[dayVal - 1] else null
                    }.joinToString(", ")
                    "Every $interval weeks ($formattedDays)"
                } else if (interval > 1) {
                    "Every $interval weeks"
                } else if (!days.isNullOrEmpty()) {
                    val formattedDays = days.sorted().mapNotNull { dayVal ->
                        if (dayVal in 1..7) dayNames[dayVal - 1] else null
                    }.joinToString(", ")
                    "Weekly ($formattedDays)"
                } else {
                    "Custom"
                }
            }
        }
        return if (targetFreq.isRollingInterval) "$base (Rolling)" else base
    }

    /**
     * Gets the scheduled times as formatted strings (e.g., ["8:00 AM", "2:00 PM"])
     */
    @RequiresApi(Build.VERSION_CODES.O)
    fun getFormattedScheduledTimes(): List<String> {
        return scheduledTimes.map { time ->
            val hour = time.hour
            val minute = time.minute
            val amPm = if (hour < 12) "AM" else "PM"
            val displayHour = if (hour % 12 == 0) 12 else hour % 12
            String.format(java.util.Locale.US, "%d:%02d %s", displayHour, minute, amPm)
        }
    }

    /**
     * Calculates the number of inventory stock units to deduct when this medication is taken,
     * optionally taking into account a slot-specific custom dosage.
     *
     * - For solid medications measured by chemical strength (MG, MCG): physical stock is tracked
     *   in count of units/pills (e.g. 150 pills in a bottle). Taking a dose consumes 1 unit (not 150/500 units).
     * - For TABLET / CAPSULE / AMPULE: deducts the exact tablet/capsule quantity (supporting half doses e.g. 0.5, 1.5;
     *   defaulting to 1.0 if dosage is outside 0.1..10.0 or if an unusually large number like 500 was entered representing mg strength).
     * - For liquid / drops (ML, DROP, PUFF, SPRAY): deducts the specified dose quantity (at least 0.1).
     */
    fun getStockDeductionAmount(
        time: LocalTime? = null,
        dosageOverride: Double? = null,
        dateTime: LocalDateTime? = null
    ): Double {
        // Guard: Prefer dosageOverride, then full LocalDateTime (DOW_ and phase-aware), then LocalTime fallback (#123, #132)
        val targetDosage = dosageOverride ?: if (dateTime != null) getDosageForDateTime(dateTime) else getDosageForTime(time)
        return when (dosageUnit) {
            // Chemical strength, potency, or unspecified dosage units: stock counts discrete physical units (1 per intake)
            DosageUnit.MG, DosageUnit.MCG, DosageUnit.G, DosageUnit.IU, DosageUnit.MEQ, DosageUnit.NONE -> 1.0
            // Unit containers/discrete items: deduct exact dose count if in reasonable single intake range (supporting fractional half doses e.g. 0.5, 1.5)
            DosageUnit.TABLET, DosageUnit.CAPSULE, DosageUnit.AMPULE, DosageUnit.SACHET, DosageUnit.SCOOP -> {
                if (targetDosage in 0.1..10.0) targetDosage else 1.0
            }
            // Continuous/metered quantities (drops, liquid mL, inhaler puffs, spray): deduct specified dose count
            DosageUnit.DROP, DosageUnit.ML, DosageUnit.PUFF, DosageUnit.SPRAY -> {
                if (targetDosage > 0.0) targetDosage.coerceAtLeast(0.1) else 1.0
            }
        }
    }

    /**
     * Calculates the estimated refill quantity needed for a given number of supply days.
     * Accurately accounts for frequency pattern, interval, dose amount, and dosage unit.
     */
    @JvmOverloads
    fun calculateRefillQuantity(
        supplyDays: Int,
        weekendDays: Set<java.time.DayOfWeek> = com.example.dosezy.utils.TimeFormatUtils.DEFAULT_WEEKEND_DAYS
    ): Int {
        val days = supplyDays.coerceAtLeast(1)
        // Guard: Restrict 100-drops-per-bottle conversion to DROP or NONE+DROPS so chemical strength (MG, IU, G) or ML values are never divided as drop counts (#BUG-REFILL-DROPS-STRENGTH)
        val isDrop = dosageUnit == DosageUnit.DROP || (dosageUnit == DosageUnit.NONE && pillShape == PillShape.DROPS)

        // Guard: Anchor multi-phase supply refills at max(today, earliest phase start) so historical phases never skew remaining supply
        if (!phases.isNullOrEmpty()) {
            val anchorStart = maxOf(LocalDate.now(), phases.minOf { it.startDate })
            var totalUnits = 0.0
            val prnDaysByDosage = mutableMapOf<Double, Int>()
            for (offset in 0 until days) {
                val d = anchorStart.plusDays(offset.toLong())
                val phase = resolvePhaseForDate(d) ?: continue
                if (phase.frequency.pattern == FrequencyPattern.AS_NEEDED) {
                    // Guard: Accumulate PRN phase days for 1-per-3-days fallback estimation matching single-phase AS_NEEDED math
                    prnDaysByDosage[phase.dosage] = (prnDaysByDosage[phase.dosage] ?: 0) + 1
                    continue
                }
                if (phase.frequency.pattern == FrequencyPattern.EVERY_X_HOURS) {
                    val intervalMins = phase.frequency.effectiveIntervalMinutes().toLong()
                    val firstTime = (phase.scheduledTimes.firstOrNull() ?: LocalTime.of(8, 0)).withSecond(0).withNano(0)
                    var cursor = LocalDateTime.of(phase.startDate, firstTime)
                    val dayStart = d.atStartOfDay()
                    val dayEnd = d.plusDays(1).atStartOfDay()
                    if (cursor.isBefore(dayStart)) {
                        val minsDiff = java.time.Duration.between(cursor, dayStart).toMinutes()
                        val steps = (minsDiff / intervalMins).coerceAtLeast(0)
                        cursor = cursor.plusMinutes(steps * intervalMins)
                        while (cursor.isBefore(dayStart)) cursor = cursor.plusMinutes(intervalMins)
                    }
                    while (cursor.isBefore(dayEnd)) {
                        totalUnits += unitConsumptionForSlot(phase.getDosageForDateTime(cursor), isDrop)
                        cursor = cursor.plusMinutes(intervalMins)
                    }
                } else {
                    val evalPhaseMed = copy(
                        startDate = phase.startDate,
                        endDate = phase.effectiveEndDate(),
                        frequency = phase.frequency,
                        scheduledTimes = phase.scheduledTimes,
                        weekendScheduledTimes = phase.weekendScheduledTimes,
                        timesPerDay = phase.timesPerDay,
                        dosage = phase.dosage,
                        customDosages = phase.customDosages,
                        phases = null
                    )
                    if (com.example.dosezy.domain.ScheduleRecurrenceEngine.shouldTakeOnDate(evalPhaseMed, d)) {
                        val dateTimes = phase.effectiveScheduledTimesForDate(d, weekendDays)
                        val phaseTimes = if (dateTimes.isNotEmpty()) {
                            dateTimes
                        } else {
                            val count = phase.timesPerDay.coerceAtLeast(1)
                            List(count) { idx -> LocalTime.of(8, 0).plusHours((idx * (12 / count.coerceAtLeast(1))).toLong()) }
                        }
                        for (t in phaseTimes) {
                            totalUnits += unitConsumptionForSlot(phase.getDosageForDateTime(LocalDateTime.of(d, t)), isDrop)
                        }
                    }
                }
            }
            prnDaysByDosage.forEach { (prnDosage, prnDays) ->
                val estimatedPrnDoses = kotlin.math.ceil(prnDays.toDouble() / 3.0).coerceAtLeast(1.0)
                totalUnits += estimatedPrnDoses * unitConsumptionForSlot(prnDosage, isDrop)
            }
            return if (isDrop) {
                kotlin.math.ceil(totalUnits / 100.0).toInt().coerceAtLeast(1)
            } else {
                kotlin.math.ceil(totalUnits).toInt().coerceAtLeast(1)
            }
        }

        // Guard: When day-of-week dosing or alternate weekend timers are configured, sum exact upcoming day-by-day schedule from maxOf(today, startDate) (#191)
        if ((hasDayOfWeekDosages() || !weekendScheduledTimes.isNullOrEmpty()) && frequency.pattern != FrequencyPattern.AS_NEEDED) {
            val today = LocalDate.now()
            val windowStart = maxOf(today, startDate ?: today)
            if (frequency.pattern == FrequencyPattern.EVERY_X_HOURS) {
                val intervalMins = frequency.effectiveIntervalMinutes().toLong()
                // Guard: Anchor EVERY_X_HOURS timeline at canonical 2020-01-01 fallback when startDate is null, matching ScheduleRecurrenceEngine
                var cursor = (startDate ?: LocalDate.of(2020, 1, 1)).atTime(scheduledTimes.firstOrNull() ?: LocalTime.of(8, 0))
                val windowStartDt = windowStart.atStartOfDay()
                if (cursor.isBefore(windowStartDt)) {
                    val diffMins = java.time.Duration.between(cursor, windowStartDt).toMinutes()
                    val steps = (diffMins + intervalMins - 1L) / intervalMins
                    cursor = cursor.plusMinutes(steps * intervalMins)
                }
                val limit = windowStartDt.plusMinutes(days.toLong() * 1440L)
                var totalUnits = 0.0
                while (cursor.isBefore(limit)) {
                    totalUnits += unitConsumptionForSlot(getDosageForDateTime(cursor), isDrop)
                    cursor = cursor.plusMinutes(intervalMins)
                }
                return if (isDrop) {
                    kotlin.math.ceil(totalUnits / 100.0).toInt().coerceAtLeast(1)
                } else {
                    kotlin.math.ceil(totalUnits).toInt().coerceAtLeast(1)
                }
            } else {
                // Guard: Preserve null startDate in evalMed so CYCLICAL/EVERY_X_DAYS/CUSTOM anchor identically to ScheduleRecurrenceEngine (#BUG-REFILL-NULL-ANCHOR)
                val evalMed = copy(endDate = null)
                var totalUnits = 0.0
                for (offset in 0 until days) {
                    val d = windowStart.plusDays(offset.toLong())
                    if (com.example.dosezy.domain.ScheduleRecurrenceEngine.shouldTakeOnDate(evalMed, d)) {
                        val dateTimes = effectiveScheduledTimesForDate(d, weekendDays)
                        val effectiveTimes = if (dateTimes.isNotEmpty()) {
                            dateTimes
                        } else {
                            val count = timesPerDay.coerceAtLeast(1)
                            List(count) { idx -> LocalTime.of(8, 0).plusHours((idx * (12 / count.coerceAtLeast(1))).toLong()) }
                        }
                        for (t in effectiveTimes) {
                            totalUnits += unitConsumptionForSlot(getDosageForDateTime(LocalDateTime.of(d, t)), isDrop)
                        }
                    }
                }
                return if (isDrop) {
                    kotlin.math.ceil(totalUnits / 100.0).toInt().coerceAtLeast(1)
                } else {
                    kotlin.math.ceil(totalUnits).toInt().coerceAtLeast(1)
                }
            }
        }

        val totalIntakes: Double = when (frequency.pattern) {
            FrequencyPattern.DAILY -> {
                (timesPerDay.coerceAtLeast(1) * days).toDouble()
            }
            FrequencyPattern.WEEKLY -> {
                // Guard: Use takeIf to ensure empty day collections fall back to daysPerWeek or 1 to prevent 0 refill calculation (#BUG-REFILL-EMPTY-DAYS)
                val daysPerWk = frequency.selectedDaysOfWeek?.takeIf { it.isNotEmpty() }?.size ?: frequency.daysPerWeek ?: 1
                val totalDoseDays = kotlin.math.ceil((daysPerWk.toDouble() / 7.0) * days)
                totalDoseDays * timesPerDay.coerceAtLeast(1)
            }
            FrequencyPattern.MONTHLY -> {
                // Guard: Use takeIf to ensure empty day collections fall back to daysPerMonth or 1 to prevent 0 refill calculation (#BUG-REFILL-EMPTY-DAYS)
                val daysPerMo = frequency.selectedDaysOfMonth?.takeIf { it.isNotEmpty() }?.size ?: frequency.daysPerMonth ?: 1
                val totalDoseDays = kotlin.math.ceil((daysPerMo.toDouble() / 30.0) * days)
                totalDoseDays * timesPerDay.coerceAtLeast(1)
            }
            FrequencyPattern.EVERY_X_DAYS -> {
                val interval = (frequency.intervalDays ?: 2).coerceAtLeast(1)
                val totalDoseDays = kotlin.math.ceil(days.toDouble() / interval.toDouble())
                totalDoseDays * timesPerDay.coerceAtLeast(1)
            }
            FrequencyPattern.EVERY_X_HOURS -> {
                // Guard: Use continuous minute-level ceiling division so fractional and sub-hour intervals calculate accurate supply (#187)
                val intervalMins = frequency.effectiveIntervalMinutes()
                kotlin.math.ceil((days.toDouble() * 1440.0) / intervalMins.toDouble())
            }
            FrequencyPattern.AS_NEEDED -> {
                // PRN estimate: safe non-overdose estimate (~1 dose per 3 days)
                val estimatedDays = kotlin.math.ceil(days.toDouble() / 3.0)
                estimatedDays.coerceAtLeast(1.0)
            }
            FrequencyPattern.CYCLICAL -> {
                // Guard: Cyclical calculation for active vs rest days (#141)
                val active = (frequency.cycleActiveDays ?: 21).coerceAtLeast(1)
                val rest = (frequency.cycleRestDays ?: 7).coerceAtLeast(0)
                val cycleLength = active + rest
                val effectiveTimes = timesPerDay.coerceAtLeast(1)
                val totalDoseDays = if (cycleLength > 0) {
                    val fullCycles = days / cycleLength
                    val remainder = days % cycleLength
                    (fullCycles * active) + minOf(remainder, active)
                } else days
                (totalDoseDays * effectiveTimes).toDouble()
            }
            FrequencyPattern.CUSTOM -> {
                val interval = (frequency.intervalWeeks ?: 1).coerceAtLeast(1)
                val selectedDays = frequency.selectedDaysOfWeek
                if (!selectedDays.isNullOrEmpty()) {
                    val totalDoseDays = kotlin.math.ceil((selectedDays.size.toDouble() / (7.0 * interval)) * days)
                    totalDoseDays * timesPerDay.coerceAtLeast(1)
                } else if (frequency.intervalWeeks != null && frequency.intervalWeeks > 1) {
                    val totalDoseDays = kotlin.math.ceil((1.0 / (7.0 * interval)) * days)
                    totalDoseDays * timesPerDay.coerceAtLeast(1)
                } else {
                    (timesPerDay.coerceAtLeast(1) * days).toDouble()
                }
            }
        }

        // Guard: Calculate unit consumption respecting customDosages for countable units while anchoring chemical strength (MG, MCG, G, IU, MEQ, NONE) to 1.0 unit per intake
        val dosesPerIntake: Double = when (dosageUnit) {
            DosageUnit.MG, DosageUnit.MCG, DosageUnit.G, DosageUnit.IU, DosageUnit.MEQ, DosageUnit.NONE -> 1.0
            DosageUnit.DROP -> 1.0
            // Guard: Clamp countable units (TABLET, CAPSULE, AMPULE, SACHET, SCOOP) to 0.1..10.0 range to preserve decimal doses (e.g. 0.5, 1.5, 2.5) while preventing 500x inflation when milligram strength is entered (#BUG-REFILL-STRENGTH-INFLATION)
            DosageUnit.TABLET, DosageUnit.CAPSULE, DosageUnit.AMPULE, DosageUnit.SACHET, DosageUnit.SCOOP -> {
                if (!customDosages.isNullOrEmpty() && scheduledTimes.isNotEmpty()) {
                    val totalCustom = scheduledTimes.sumOf {
                        val d = getDosageForTime(it)
                        if (d in 0.1..10.0) d else 1.0
                    }
                    totalCustom / scheduledTimes.size.toDouble()
                } else {
                    if (dosage in 0.1..10.0) dosage else 1.0
                }
            }
            DosageUnit.ML, DosageUnit.PUFF, DosageUnit.SPRAY -> {
                if (!customDosages.isNullOrEmpty() && scheduledTimes.isNotEmpty()) {
                    val totalCustom = scheduledTimes.sumOf { getDosageForTime(it) }
                    totalCustom / scheduledTimes.size.toDouble()
                } else {
                    if (dosage > 0) dosage else 1.0
                }
            }
        }

        if (isDrop) {
            val dropsPerIntake = if (dosage > 0) dosage else 1.0
            val effectiveDropsPerIntake = if (!customDosages.isNullOrEmpty() && scheduledTimes.isNotEmpty()) {
                val totalCustom = scheduledTimes.sumOf { getDosageForTime(it) }
                totalCustom / scheduledTimes.size.toDouble()
            } else dropsPerIntake
            val totalDrops = totalIntakes * effectiveDropsPerIntake
            return kotlin.math.ceil(totalDrops / 100.0).toInt().coerceAtLeast(1)
        }

        return kotlin.math.ceil(totalIntakes * dosesPerIntake).toInt().coerceAtLeast(1)
    }

    private fun unitConsumptionForSlot(slotDose: Double, isDrop: Boolean): Double {
        return when (dosageUnit) {
            DosageUnit.MG, DosageUnit.MCG, DosageUnit.G, DosageUnit.IU, DosageUnit.MEQ, DosageUnit.NONE, DosageUnit.DROP ->
                if (isDrop) (if (slotDose > 0) slotDose else 1.0) else 1.0
            DosageUnit.TABLET, DosageUnit.CAPSULE, DosageUnit.AMPULE, DosageUnit.SACHET, DosageUnit.SCOOP ->
                if (slotDose in 0.1..10.0) slotDose else 1.0
            DosageUnit.ML, DosageUnit.PUFF, DosageUnit.SPRAY ->
                if (slotDose > 0) slotDose else 1.0
        }
    }
}

enum class DosageUnit {
    MG, MCG, G, IU, ML, DROP, TABLET, CAPSULE, MEQ, PUFF, AMPULE, SPRAY, SACHET, SCOOP, NONE
}

@androidx.compose.runtime.Composable
fun DosageUnit.getLocalizedName(isPlural: Boolean = false): String {
    return when (this) {
        DosageUnit.MG -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.unit_mg)
        DosageUnit.MCG -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.unit_mcg)
        DosageUnit.G -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.unit_g)
        DosageUnit.IU -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.unit_iu)
        DosageUnit.ML -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.unit_ml)
        DosageUnit.DROP -> androidx.compose.ui.res.stringResource(if (isPlural) com.example.dosezy.R.string.unit_drops else com.example.dosezy.R.string.unit_drop)
        DosageUnit.TABLET -> androidx.compose.ui.res.stringResource(if (isPlural) com.example.dosezy.R.string.unit_tablets else com.example.dosezy.R.string.unit_tablet)
        DosageUnit.CAPSULE -> androidx.compose.ui.res.stringResource(if (isPlural) com.example.dosezy.R.string.unit_capsules else com.example.dosezy.R.string.unit_capsule)
        DosageUnit.MEQ -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.unit_meq)
        DosageUnit.PUFF -> androidx.compose.ui.res.stringResource(if (isPlural) com.example.dosezy.R.string.unit_puffs else com.example.dosezy.R.string.unit_puff)
        DosageUnit.AMPULE -> androidx.compose.ui.res.stringResource(if (isPlural) com.example.dosezy.R.string.unit_ampules else com.example.dosezy.R.string.unit_ampule)
        DosageUnit.SPRAY -> androidx.compose.ui.res.stringResource(if (isPlural) com.example.dosezy.R.string.unit_sprays else com.example.dosezy.R.string.unit_spray)
        DosageUnit.SACHET -> androidx.compose.ui.res.stringResource(if (isPlural) com.example.dosezy.R.string.unit_sachets else com.example.dosezy.R.string.unit_sachet)
        DosageUnit.SCOOP -> androidx.compose.ui.res.stringResource(if (isPlural) com.example.dosezy.R.string.unit_scoops else com.example.dosezy.R.string.unit_scoop)
        DosageUnit.NONE -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.unit_none)
    }
}

fun DosageUnit.getLocalizedName(context: android.content.Context, isPlural: Boolean = false): String {
    return when (this) {
        DosageUnit.MG -> context.getString(com.example.dosezy.R.string.unit_mg)
        DosageUnit.MCG -> context.getString(com.example.dosezy.R.string.unit_mcg)
        DosageUnit.G -> context.getString(com.example.dosezy.R.string.unit_g)
        DosageUnit.IU -> context.getString(com.example.dosezy.R.string.unit_iu)
        DosageUnit.ML -> context.getString(com.example.dosezy.R.string.unit_ml)
        DosageUnit.DROP -> context.getString(if (isPlural) com.example.dosezy.R.string.unit_drops else com.example.dosezy.R.string.unit_drop)
        DosageUnit.TABLET -> context.getString(if (isPlural) com.example.dosezy.R.string.unit_tablets else com.example.dosezy.R.string.unit_tablet)
        DosageUnit.CAPSULE -> context.getString(if (isPlural) com.example.dosezy.R.string.unit_capsules else com.example.dosezy.R.string.unit_capsule)
        DosageUnit.MEQ -> context.getString(com.example.dosezy.R.string.unit_meq)
        DosageUnit.PUFF -> context.getString(if (isPlural) com.example.dosezy.R.string.unit_puffs else com.example.dosezy.R.string.unit_puff)
        DosageUnit.AMPULE -> context.getString(if (isPlural) com.example.dosezy.R.string.unit_ampules else com.example.dosezy.R.string.unit_ampule)
        DosageUnit.SPRAY -> context.getString(if (isPlural) com.example.dosezy.R.string.unit_sprays else com.example.dosezy.R.string.unit_spray)
        DosageUnit.SACHET -> context.getString(if (isPlural) com.example.dosezy.R.string.unit_sachets else com.example.dosezy.R.string.unit_sachet)
        DosageUnit.SCOOP -> context.getString(if (isPlural) com.example.dosezy.R.string.unit_scoops else com.example.dosezy.R.string.unit_scoop)
        DosageUnit.NONE -> context.getString(com.example.dosezy.R.string.unit_none)
    }
}

enum class MedicationForm {
    PILL, TABLET, CAPSULE, GELCAP, INJECTION, INHALATION, DROPS, LIQUID, SPRAY, PATCH, SACHET, POWDER
}

@androidx.compose.runtime.Composable
fun MedicationForm.getLocalizedName(): String {
    return when (this) {
        MedicationForm.PILL -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.med_form_pill)
        MedicationForm.TABLET -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.med_form_tablet)
        MedicationForm.CAPSULE -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.med_form_capsule)
        MedicationForm.GELCAP -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.med_form_gelcap)
        MedicationForm.INJECTION -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.med_form_injection)
        MedicationForm.INHALATION -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.med_form_inhalation)
        MedicationForm.DROPS -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.med_form_drops)
        MedicationForm.LIQUID -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.med_form_liquid)
        MedicationForm.SPRAY -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.med_form_spray)
        MedicationForm.PATCH -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.med_form_patch)
        MedicationForm.SACHET -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.med_form_sachet)
        MedicationForm.POWDER -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.med_form_powder)
    }
}

fun MedicationForm.getLocalizedName(context: android.content.Context): String {
    return when (this) {
        MedicationForm.PILL -> context.getString(com.example.dosezy.R.string.med_form_pill)
        MedicationForm.TABLET -> context.getString(com.example.dosezy.R.string.med_form_tablet)
        MedicationForm.CAPSULE -> context.getString(com.example.dosezy.R.string.med_form_capsule)
        MedicationForm.GELCAP -> context.getString(com.example.dosezy.R.string.med_form_gelcap)
        MedicationForm.INJECTION -> context.getString(com.example.dosezy.R.string.med_form_injection)
        MedicationForm.INHALATION -> context.getString(com.example.dosezy.R.string.med_form_inhalation)
        MedicationForm.DROPS -> context.getString(com.example.dosezy.R.string.med_form_drops)
        MedicationForm.LIQUID -> context.getString(com.example.dosezy.R.string.med_form_liquid)
        MedicationForm.SPRAY -> context.getString(com.example.dosezy.R.string.med_form_spray)
        MedicationForm.PATCH -> context.getString(com.example.dosezy.R.string.med_form_patch)
        MedicationForm.SACHET -> context.getString(com.example.dosezy.R.string.med_form_sachet)
        MedicationForm.POWDER -> context.getString(com.example.dosezy.R.string.med_form_powder)
    }
}

enum class PillShape {
    ROUND, CAPSULE, OVAL, LIQUID, INHALER, INJECTION, DROPS, PATCH, SPRAY, SACHET
}

@androidx.compose.runtime.Composable
fun PillShape.getLocalizedName(): String {
    return when (this) {
        PillShape.ROUND -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.pill_shape_round)
        PillShape.CAPSULE -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.pill_shape_capsule)
        PillShape.OVAL -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.pill_shape_oval)
        PillShape.LIQUID -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.pill_shape_liquid)
        PillShape.INHALER -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.pill_shape_inhaler)
        PillShape.INJECTION -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.pill_shape_injection)
        PillShape.DROPS -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.pill_shape_drops)
        PillShape.PATCH -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.pill_shape_patch)
        PillShape.SPRAY -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.pill_shape_spray)
        PillShape.SACHET -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.pill_shape_sachet)
    }
}

data class Frequency(
    val pattern: FrequencyPattern,
    val daysPerWeek: Int? = null,
    val daysPerMonth: Int? = null,
    val selectedDaysOfWeek: List<Int>? = null,  // 1=Mon, 2=Tue, ..., 7=Sun (ISO)
    val selectedDaysOfMonth: List<Int>? = null,  // 1-31
    val intervalHours: Int? = null,              // for EVERY_X_HOURS whole hours (e.g. 4, 6, 8, 12)
    // Guard: Minute-level interval precision supporting decimal hours and < 1h dosing (e.g. 3.5h = 210 min, 0.5h = 30 min) (#187)
    val intervalMinutes: Int? = null,
    val intervalDays: Int? = null,               // for EVERY_X_DAYS (e.g. 2, 3, 5)
    val intervalWeeks: Int? = null,              // for CUSTOM (e.g. 2 for every 2 weeks)
    val isRollingInterval: Boolean = false,      // for DAILY, EVERY_X_HOURS, EVERY_X_DAYS (#119)
    val cycleActiveDays: Int? = null,            // for CYCLICAL (e.g. 21) (#141)
    val cycleRestDays: Int? = null,              // for CYCLICAL (e.g. 7) (#141)
    val asNeededIntervalHours: Int? = null,      // for AS_NEEDED minimum interval (#142)
    val asNeededNotifyEligible: Boolean = true   // for AS_NEEDED alert when next dose eligible (#142)
) {
    /**
     * Resolves interval in minutes for EVERY_X_HOURS (5 min .. 1440 min / 24h).
     */
    fun effectiveIntervalMinutes(): Int {
        val explicitMins = intervalMinutes?.takeIf { it > 0 }
        if (explicitMins != null) return explicitMins.coerceIn(5, 1440)
        return ((intervalHours ?: 4).coerceIn(1, 24)) * 60
    }

    /**
     * Formats interval for editable hours input field ("4", "3.5", "0.5").
     */
    fun formatIntervalHoursDisplay(): String {
        val mins = effectiveIntervalMinutes()
        if (mins % 60 == 0) return (mins / 60).toString()
        val hoursVal = mins / 60.0
        val rounded = Math.round(hoursVal * 100.0) / 100.0
        return String.format(java.util.Locale.US, "%.2f", rounded)
            .trimEnd('0')
            .trimEnd('.')
    }
}

enum class FrequencyPattern {
    DAILY, WEEKLY, MONTHLY, EVERY_X_HOURS, EVERY_X_DAYS, CUSTOM, AS_NEEDED, CYCLICAL
}

@androidx.compose.runtime.Composable
fun FrequencyPattern.getLocalizedName(): String {
    return when (this) {
        FrequencyPattern.DAILY -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.freq_daily)
        FrequencyPattern.WEEKLY -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.freq_weekly)
        FrequencyPattern.MONTHLY -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.freq_monthly)
        FrequencyPattern.CUSTOM -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.freq_custom)
        FrequencyPattern.AS_NEEDED -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.freq_as_needed)
        FrequencyPattern.EVERY_X_HOURS -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.freq_every_x_hours)
        FrequencyPattern.EVERY_X_DAYS -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.freq_every_x_days)
        FrequencyPattern.CYCLICAL -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.freq_cyclical)
    }
}

@androidx.compose.runtime.Composable
fun Medicine.getLocalizedDosageDisplay(
    time: LocalTime? = null,
    dosageOverride: Double? = null,
    dateTime: LocalDateTime? = null
): String {
    val targetDosage = resolveDisplayDosage(time, dosageOverride, dateTime)
    return com.example.dosezy.utils.DosageFormatUtils.formatLocalizedDosageDisplay(targetDosage, dosageUnit)
}

// Guard: Context-aware overload for widgets, alarms, and notification receivers that use LocaleHelper localizedContext
fun Medicine.getLocalizedDosageDisplay(
    context: android.content.Context,
    time: LocalTime? = null,
    dosageOverride: Double? = null,
    dateTime: LocalDateTime? = null
): String {
    val targetDosage = resolveDisplayDosage(time, dosageOverride, dateTime)
    return com.example.dosezy.utils.DosageFormatUtils.formatLocalizedDosageDisplay(context, targetDosage, dosageUnit)
}

@androidx.compose.runtime.Composable
fun Medicine.getLocalizedFrequencyDisplay(date: LocalDate = LocalDate.now()): String {
    val targetFreq = effectiveFrequency(date)
    val base = when (targetFreq.pattern) {
        FrequencyPattern.DAILY -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.freq_daily)
        FrequencyPattern.AS_NEEDED -> {
            val interval = targetFreq.asNeededIntervalHours
            if (interval != null && interval > 0) {
                androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.freq_as_needed_interval_format, interval)
            } else {
                androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.freq_as_needed)
            }
        }
        FrequencyPattern.CYCLICAL -> {
            val active = targetFreq.cycleActiveDays ?: 21
            val rest = targetFreq.cycleRestDays ?: 7
            androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.freq_cycle_format, active, rest)
        }
        FrequencyPattern.EVERY_X_HOURS -> {
            val mins = targetFreq.effectiveIntervalMinutes()
            when {
                mins % 60 == 0 -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.freq_every_hours_format, mins / 60)
                (mins * 100) % 60 == 0 -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.freq_every_hours_decimal_format, targetFreq.formatIntervalHoursDisplay())
                else -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.freq_every_minutes_format, mins)
            }
        }
        FrequencyPattern.EVERY_X_DAYS -> {
            val days = targetFreq.intervalDays ?: 2
            androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.freq_every_days_format, days)
        }
        FrequencyPattern.WEEKLY -> {
            val days = targetFreq.selectedDaysOfWeek?.takeIf { it.isNotEmpty() }
            if (days != null) {
                val config = androidx.compose.ui.platform.LocalConfiguration.current
                val locale = androidx.core.os.ConfigurationCompat.getLocales(config)[0] ?: java.util.Locale.getDefault()
                val dayLabels = days.sorted().mapNotNull { d ->
                    if (d in 1..7) java.time.DayOfWeek.of(d).getDisplayName(java.time.format.TextStyle.SHORT, locale) else null
                }.joinToString(", ")
                val countLabel = if (days.size == 1) {
                    androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.time_per_week_format, 1)
                } else {
                    androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.times_per_week_format, days.size)
                }
                if (dayLabels.isNotBlank()) "$countLabel ($dayLabels)" else countLabel
            } else {
                val count = targetFreq.daysPerWeek ?: 7
                if (count == 1) {
                    androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.time_per_week_format, 1)
                } else {
                    androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.times_per_week_format, count)
                }
            }
        }
        FrequencyPattern.MONTHLY -> {
            val days = targetFreq.selectedDaysOfMonth?.takeIf { it.isNotEmpty() }?.size ?: targetFreq.daysPerMonth ?: 30
            if (days == 1) {
                androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.time_per_month_format, 1)
            } else {
                androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.times_per_month_format, days)
            }
        }
        FrequencyPattern.CUSTOM -> {
            val interval = targetFreq.intervalWeeks ?: 1
            val days = targetFreq.selectedDaysOfWeek?.takeIf { it.isNotEmpty() }
            val dayLabels = days?.let { selected ->
                val config = androidx.compose.ui.platform.LocalConfiguration.current
                val locale = androidx.core.os.ConfigurationCompat.getLocales(config)[0] ?: java.util.Locale.getDefault()
                selected.sorted().mapNotNull { d ->
                    if (d in 1..7) java.time.DayOfWeek.of(d).getDisplayName(java.time.format.TextStyle.SHORT, locale) else null
                }.joinToString(", ")
            }.orEmpty()
            when {
                interval > 1 && dayLabels.isNotBlank() ->
                    androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.custom_recurrence_summary, interval, dayLabels)
                interval > 1 ->
                    androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.freq_every_x_weeks_format, interval)
                dayLabels.isNotBlank() ->
                    "${androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.freq_every_x_weeks_format, 1)} ($dayLabels)"
                else -> androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.freq_custom)
            }
        }
    }
    return if (targetFreq.isRollingInterval) {
        "$base (${androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.freq_rolling_badge)})"
    } else {
        base
    }
}

/**
 * Normalizes Eastern Arabic-Indic numerals (\u0660-\u0669), Persian/Urdu numerals (\u06F0-\u06F9),
 * Devanagari numerals (\u0966-\u096F), Bengali numerals (\u09E6-\u09EF),
 * and localized decimal separators (\u066B, comma) into standard ASCII numbers and periods.
 */
fun String.normalizeArabicDigits(): String {
    return this.map { c ->
        when (c) {
            in '\u0660'..'\u0669' -> '0' + (c - '\u0660')
            in '\u06F0'..'\u06F9' -> '0' + (c - '\u06F0')
            in '\u0966'..'\u096F' -> '0' + (c - '\u0966')
            in '\u09E6'..'\u09EF' -> '0' + (c - '\u09E6')
            '\u066B', ',' -> '.'
            else -> c
        }
    }.joinToString("")
}