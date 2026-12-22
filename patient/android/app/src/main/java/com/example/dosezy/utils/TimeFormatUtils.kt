package com.example.dosezy.utils

import android.content.Context
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.data.model.WeekendDays
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Date
import java.util.Locale

// Guard: Core library desugaring enables java.time on API 24+; do not restrict to Android O (API 26+) so Android 7.0/7.1 devices format time correctly
object TimeFormatUtils {

    /**
     * Resolves [TimeFormat.SYSTEM] (or null) to concrete [TimeFormat.HOUR_12] or [TimeFormat.HOUR_24]
     * using Android's OS 24-hour preference when [context] is available, falling back to locale default.
     */
    fun resolve(
        timeFormat: TimeFormat?,
        context: Context? = null,
        locale: Locale = Locale.getDefault()
    ): TimeFormat {
        return when (timeFormat) {
            TimeFormat.HOUR_12 -> TimeFormat.HOUR_12
            TimeFormat.HOUR_24 -> TimeFormat.HOUR_24
            TimeFormat.SYSTEM, null -> {
                if (context != null) {
                    if (android.text.format.DateFormat.is24HourFormat(context)) {
                        TimeFormat.HOUR_24
                    } else {
                        TimeFormat.HOUR_12
                    }
                } else {
                    val pattern = try {
                        DateTimeFormatterBuilder.getLocalizedDateTimePattern(
                            null,
                            FormatStyle.SHORT,
                            IsoChronology.INSTANCE,
                            locale
                        )
                    } catch (_: Exception) {
                        ""
                    }
                    if (pattern.contains('H') || pattern.contains('k')) {
                        TimeFormat.HOUR_24
                    } else {
                        TimeFormat.HOUR_12
                    }
                }
            }
        }
    }

    fun is24Hour(
        timeFormat: TimeFormat?,
        context: Context? = null,
        locale: Locale = Locale.getDefault()
    ): Boolean = resolve(timeFormat, context, locale) == TimeFormat.HOUR_24

    fun formatTime(
        localDateTime: LocalDateTime,
        timeFormat: TimeFormat,
        locale: Locale = Locale.getDefault(),
        context: Context? = null
    ): String {
        val resolved = resolve(timeFormat, context, locale)
        val formatter = when (resolved) {
            TimeFormat.HOUR_24 -> DateTimeFormatter.ofPattern("HH:mm", locale)
            else -> DateTimeFormatter.ofPattern("h:mm a", locale)
        }
        return localDateTime.format(formatter)
    }

    fun formatLocalTime(
        localTime: LocalTime,
        timeFormat: TimeFormat,
        locale: Locale = Locale.getDefault(),
        context: Context? = null
    ): String {
        val resolved = resolve(timeFormat, context, locale)
        val formatter = when (resolved) {
            TimeFormat.HOUR_24 -> DateTimeFormatter.ofPattern("HH:mm", locale)
            else -> DateTimeFormatter.ofPattern("h:mm a", locale)
        }
        return localTime.format(formatter)
    }

    /**
     * Returns true when the recorded intake timestamp differs meaningfully (>= 1 min or different date)
     * from the scheduled time so UI cards can surface the actual recorded intake time (#188).
     */
    fun hasDistinctTakenAt(scheduledDateTime: LocalDateTime, takenAt: LocalDateTime?): Boolean {
        if (takenAt == null) return false
        if (takenAt.toLocalDate() != scheduledDateTime.toLocalDate()) return true
        val diffMins = kotlin.math.abs(
            java.time.Duration.between(
                scheduledDateTime.withSecond(0).withNano(0),
                takenAt.withSecond(0).withNano(0)
            ).toMinutes()
        )
        return diffMins >= 1L
    }

    /**
     * Formats [takenAt] cleanly for intake badges and action dialogs, including date when taken on a different day (#188).
     */
    fun formatTakenAtDisplay(
        scheduledDateTime: LocalDateTime,
        takenAt: LocalDateTime,
        timeFormat: TimeFormat,
        locale: Locale = Locale.getDefault(),
        context: Context? = null
    ): String {
        val timeStr = formatTime(takenAt, timeFormat, locale, context)
        return if (takenAt.toLocalDate() == scheduledDateTime.toLocalDate()) {
            timeStr
        } else {
            val dateStr = takenAt.toLocalDate().format(
                DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
            )
            "$dateStr, $timeStr"
        }
    }

    // Guard: Trim and try fallback patterns (unspaced AM/PM, single-digit 24h) to prevent DateTimeParseException (#BUG-TIME-PARSING-FLEXIBLE)
    fun parseTime(
        timeString: String,
        timeFormat: TimeFormat,
        locale: Locale = Locale.getDefault(),
        context: Context? = null
    ): Date? {
        val trimmed = timeString.trim()
        val resolved = resolve(timeFormat, context, locale)
        val patterns = when (resolved) {
            TimeFormat.HOUR_24 -> listOf("HH:mm", "H:mm")
            else -> listOf("h:mm a", "hh:mm a", "h:mma", "hh:mma")
        }
        for (pattern in patterns) {
            try {
                val formatter = DateTimeFormatter.ofPattern(pattern, locale)
                val localTime = LocalTime.parse(trimmed, formatter)
                return Date.from(localTime.atDate(java.time.LocalDate.now()).atZone(java.time.ZoneId.systemDefault()).toInstant())
            } catch (_: Exception) {}
        }
        return null
    }

    /**
     * Standard date formatting helper enforcing consistent date display (e.g. "20 Nov" or "20 Nov 2026") (#F15).
     */
    fun formatStandardDate(date: java.time.LocalDate, locale: Locale = Locale.getDefault(), includeYear: Boolean = true): String {
        val pattern = if (includeYear) "d MMM yyyy" else "d MMM"
        return date.format(DateTimeFormatter.ofPattern(pattern, locale))
    }

    val DEFAULT_WEEKEND_DAYS: Set<DayOfWeek> = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)

    // Fallback region set used only when android.icu.util.Calendar is stubbed (e.g., plain JVM unit tests)
    private val FRI_SAT_WEEKEND_REGIONS: Set<String> = setOf(
        "AE", "AF", "BH", "DJ", "DZ", "EG", "IL", "IQ", "JO", "KW", "LY", "OM", "PS", "QA", "SA", "SD", "SY", "YE"
    )

    /**
     * Resolves concrete weekend [WeekendDays] pair (`SAT_SUN` or `FRI_SAT`) from profile setting
     * or OS ICU region week data (API 24+), falling back safely to `SAT_SUN` (#191).
     */
    fun resolveWeekendDaysOption(
        weekendDays: WeekendDays?,
        locale: Locale = Locale.getDefault()
    ): WeekendDays {
        return when (weekendDays) {
            WeekendDays.SAT_SUN -> WeekendDays.SAT_SUN
            WeekendDays.FRI_SAT -> WeekendDays.FRI_SAT
            WeekendDays.SYSTEM, null -> {
                // Guard: When explicit app language leaves both locale.country and Locale.getDefault().country blank, fall back to OS system locale so region weekend rules remain intact
                val defaultLocale = Locale.getDefault()
                val effectiveLocale = when {
                    !locale.country.isNullOrBlank() -> locale
                    !defaultLocale.country.isNullOrBlank() -> defaultLocale
                    else -> com.example.dosezy.utils.LocaleHelper.getSystemDefaultLocale()
                }
                val icuDetectedFriSat = runCatching {
                    val cal = android.icu.util.Calendar.getInstance(android.icu.util.ULocale.forLocale(effectiveLocale))
                    val weekData = cal?.weekData ?: if (!effectiveLocale.country.isNullOrBlank()) {
                        android.icu.util.Calendar.getWeekDataForRegion(effectiveLocale.country.uppercase(Locale.US))
                    } else {
                        null
                    }
                    if (weekData != null) {
                        weekData.weekendOnset == android.icu.util.Calendar.FRIDAY &&
                            weekData.weekendCease == android.icu.util.Calendar.SATURDAY
                    } else {
                        effectiveLocale.country.uppercase(Locale.US) in FRI_SAT_WEEKEND_REGIONS
                    }
                }.getOrElse {
                    effectiveLocale.country.uppercase(Locale.US) in FRI_SAT_WEEKEND_REGIONS
                }
                if (icuDetectedFriSat) WeekendDays.FRI_SAT else WeekendDays.SAT_SUN
            }
        }
    }

    fun resolveWeekendDayOfWeeks(
        weekendDays: WeekendDays?,
        locale: Locale = Locale.getDefault()
    ): Set<DayOfWeek> {
        return when (resolveWeekendDaysOption(weekendDays, locale)) {
            WeekendDays.FRI_SAT -> setOf(DayOfWeek.FRIDAY, DayOfWeek.SATURDAY)
            else -> DEFAULT_WEEKEND_DAYS
        }
    }

    fun isWeekend(
        date: LocalDate,
        weekendDays: WeekendDays?,
        locale: Locale = Locale.getDefault()
    ): Boolean = date.dayOfWeek in resolveWeekendDayOfWeeks(weekendDays, locale)
}