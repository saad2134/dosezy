package com.example.dosezy.utils

import android.content.Context
import com.example.dosezy.data.model.TimeFormat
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
}