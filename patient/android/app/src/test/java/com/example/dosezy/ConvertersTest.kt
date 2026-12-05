package com.example.dosezy

import com.example.dosezy.data.converters.Converters
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.Gender
import com.example.dosezy.data.model.Language
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.PillShape
import com.example.dosezy.data.model.Theme
import com.example.dosezy.data.model.TimeFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset

/**
 * Round-trip serialization tests for all Room [Converters].
 * Ensures data survives SQLite read/write without corruption.
 */
class ConvertersTest {

    private val converters = Converters()

    // ───────────────────────────────────────────────────────────────
    // 1. LocalDateTime ⟷ Long? (epoch millis UTC)
    // ───────────────────────────────────────────────────────────────

    @Test
    fun localDateTime_roundTrips() {
        val dt = LocalDateTime.of(2026, 9, 21, 14, 30, 0)
        val millis = converters.fromLocalDateTime(dt)
        assertNotNull(millis)
        val restored = converters.toLocalDateTime(millis)
        assertEquals(dt, restored)
    }

    @Test
    fun localDateTime_nullRoundTrips() {
        assertNull(converters.fromLocalDateTime(null))
        assertNull(converters.toLocalDateTime(null))
    }

    @Test
    fun localDateTime_epochZero() {
        // Epoch 0 should convert to 1970-01-01T00:00:00 UTC
        val restored = converters.toLocalDateTime(0L)
        assertNotNull(restored)
        assertEquals(LocalDateTime.of(1970, 1, 1, 0, 0, 0), restored)
    }

    @Test
    fun localDateTime_preservesMinuteAndSecondPrecision() {
        val dt = LocalDateTime.of(2026, 3, 15, 23, 59, 59)
        val restored = converters.toLocalDateTime(converters.fromLocalDateTime(dt))
        assertEquals(23, restored?.hour)
        assertEquals(59, restored?.minute)
        assertEquals(59, restored?.second)
    }

    @Test
    fun localDateTime_extremeEpochMillis_doesNotThrow() {
        // Guard: Verify extreme epoch millis convert safely without throwing DateTimeException
        assertNotNull(converters.toLocalDateTime(Long.MAX_VALUE))
        assertNotNull(converters.toLocalDateTime(Long.MIN_VALUE))
    }

    // ───────────────────────────────────────────────────────────────
    // 2. LocalDate ⟷ Long? (epoch millis UTC at start of day)
    // ───────────────────────────────────────────────────────────────

    @Test
    fun localDate_roundTrips() {
        val date = LocalDate.of(2026, 2, 28)
        val millis = converters.fromLocalDate(date)
        assertNotNull(millis)
        val restored = converters.toLocalDate(millis)
        assertEquals(date, restored)
    }

    @Test
    fun localDate_nullRoundTrips() {
        assertNull(converters.fromLocalDate(null))
        assertNull(converters.toLocalDate(null))
    }

    @Test
    fun localDate_leapDay() {
        val leapDay = LocalDate.of(2028, 2, 29)
        val restored = converters.toLocalDate(converters.fromLocalDate(leapDay))
        assertEquals(leapDay, restored)
    }

    @Test
    fun localDate_extremeEpochMillis_doesNotThrow() {
        // Guard: Verify extreme epoch millis convert safely without throwing DateTimeException
        assertNotNull(converters.toLocalDate(Long.MAX_VALUE))
        assertNotNull(converters.toLocalDate(Long.MIN_VALUE))
    }

    // ───────────────────────────────────────────────────────────────
    // 3. LocalTime ⟷ String? (ISO format)
    // ───────────────────────────────────────────────────────────────

    @Test
    fun localTime_roundTrips() {
        val time = LocalTime.of(14, 30, 0)
        val str = converters.fromLocalTime(time)
        assertNotNull(str)
        val restored = converters.toLocalTime(str)
        assertEquals(time, restored)
    }

    @Test
    fun localTime_midnight() {
        val midnight = LocalTime.of(0, 0, 0)
        val restored = converters.toLocalTime(converters.fromLocalTime(midnight))
        assertEquals(midnight, restored)
    }

    @Test
    fun localTime_endOfDay() {
        val eod = LocalTime.of(23, 59, 59)
        val restored = converters.toLocalTime(converters.fromLocalTime(eod))
        assertEquals(eod, restored)
    }

    @Test
    fun localTime_nullRoundTrips() {
        assertNull(converters.fromLocalTime(null))
        assertNull(converters.toLocalTime(null))
    }

    @Test
    fun localTime_invalidOrBlankString_returnsNull() {
        // Guard: Verify blank and unparseable strings return null rather than throwing DateTimeParseException
        assertNull(converters.toLocalTime(""))
        assertNull(converters.toLocalTime("   "))
        assertNull(converters.toLocalTime("invalid_time"))
        assertNull(converters.toLocalTime("25:99"))
    }

    // ───────────────────────────────────────────────────────────────
    // 4. List<LocalTime> ⟷ String? (JSON array)
    // ───────────────────────────────────────────────────────────────

    @Test
    fun localTimeList_roundTrips() {
        val times = listOf(LocalTime.of(8, 0), LocalTime.of(14, 0), LocalTime.of(21, 30))
        val json = converters.fromLocalTimeList(times)
        assertNotNull(json)
        val restored = converters.toLocalTimeList(json)
        assertEquals(times, restored)
    }

    @Test
    fun localTimeList_emptyList() {
        val empty = emptyList<LocalTime>()
        val json = converters.fromLocalTimeList(empty)
        val restored = converters.toLocalTimeList(json)
        assertNotNull(restored)
        assertEquals(0, restored!!.size)
    }

    @Test
    fun localTimeList_singleElement() {
        val single = listOf(LocalTime.of(6, 45))
        val restored = converters.toLocalTimeList(converters.fromLocalTimeList(single))
        assertEquals(single, restored)
    }

    @Test
    fun localTimeList_nullRoundTrips() {
        assertNull(converters.fromLocalTimeList(null))
        // Guard: Return emptyList() for null column values because Medicine.scheduledTimes is non-nullable
        assertEquals(emptyList<LocalTime>(), converters.toLocalTimeList(null))
    }

    @Test
    fun localTimeList_invalidOrBlankString_returnsEmptyListSafeFallback() {
        // Guard: Return emptyList() on blank strings so Room deserialization of non-nullable Medicine.scheduledTimes never throws NPE
        assertEquals(emptyList<LocalTime>(), converters.toLocalTimeList(""))
        assertEquals(emptyList<LocalTime>(), converters.toLocalTimeList("   "))

        // Guard: Verify non-array JSON and malformed text safely return emptyList rather than throwing JSONException
        assertEquals(emptyList<LocalTime>(), converters.toLocalTimeList("not_a_json_array"))
        assertEquals(emptyList<LocalTime>(), converters.toLocalTimeList("{}"))

        // Guard: Verify array with invalid entries filters out malformed items and preserves valid times
        val mixedJson = "[\"08:00\", \"invalid_entry\", \"21:30\"]"
        val restored = converters.toLocalTimeList(mixedJson)
        assertEquals(listOf(LocalTime.of(8, 0), LocalTime.of(21, 30)), restored)
    }

    // ───────────────────────────────────────────────────────────────
    // 5. Frequency ⟷ String? (JSON object)
    // ───────────────────────────────────────────────────────────────

    @Test
    fun frequency_dailyRoundTrips() {
        val freq = Frequency(FrequencyPattern.DAILY)
        val json = converters.fromFrequency(freq)
        val restored = converters.toFrequency(json)
        assertNotNull(restored)
        assertEquals(FrequencyPattern.DAILY, restored!!.pattern)
    }

    @Test
    fun frequency_weeklyWithSelectedDaysRoundTrips() {
        val freq = Frequency(
            FrequencyPattern.WEEKLY,
            selectedDaysOfWeek = listOf(1, 3, 5),
            daysPerWeek = 3
        )
        val json = converters.fromFrequency(freq)
        val restored = converters.toFrequency(json)
        assertNotNull(restored)
        assertEquals(FrequencyPattern.WEEKLY, restored!!.pattern)
        assertEquals(listOf(1, 3, 5), restored.selectedDaysOfWeek)
        assertEquals(3, restored.daysPerWeek)
    }

    @Test
    fun frequency_monthlyWithSelectedDaysRoundTrips() {
        val freq = Frequency(
            FrequencyPattern.MONTHLY,
            selectedDaysOfMonth = listOf(1, 15, 28),
            daysPerMonth = 3
        )
        val json = converters.fromFrequency(freq)
        val restored = converters.toFrequency(json)
        assertNotNull(restored)
        assertEquals(FrequencyPattern.MONTHLY, restored!!.pattern)
        assertEquals(listOf(1, 15, 28), restored.selectedDaysOfMonth)
    }

    @Test
    fun frequency_everyXDaysRoundTrips() {
        val freq = Frequency(FrequencyPattern.EVERY_X_DAYS, intervalDays = 5)
        val json = converters.fromFrequency(freq)
        val restored = converters.toFrequency(json)
        assertNotNull(restored)
        assertEquals(FrequencyPattern.EVERY_X_DAYS, restored!!.pattern)
        assertEquals(5, restored.intervalDays)
    }

    @Test
    fun frequency_everyXHoursRoundTrips() {
        val freq = Frequency(FrequencyPattern.EVERY_X_HOURS, intervalHours = 8)
        val json = converters.fromFrequency(freq)
        val restored = converters.toFrequency(json)
        assertNotNull(restored)
        assertEquals(8, restored!!.intervalHours)
    }

    @Test
    fun frequency_customEveryXWeeksRoundTrips() {
        val freq = Frequency(
            pattern = FrequencyPattern.CUSTOM,
            intervalWeeks = 2,
            selectedDaysOfWeek = listOf(1, 3, 5),
            daysPerWeek = 3
        )
        val json = converters.fromFrequency(freq)
        val restored = converters.toFrequency(json)
        assertNotNull(restored)
        assertEquals(FrequencyPattern.CUSTOM, restored!!.pattern)
        assertEquals(2, restored.intervalWeeks)
        assertEquals(listOf(1, 3, 5), restored.selectedDaysOfWeek)
        assertEquals(3, restored.daysPerWeek)
    }

    @Test
    fun frequency_rollingIntervalRoundTrips() {
        val freq = Frequency(
            pattern = FrequencyPattern.DAILY,
            isRollingInterval = true
        )
        val json = converters.fromFrequency(freq)
        val restored = converters.toFrequency(json)
        assertNotNull(restored)
        assertEquals(FrequencyPattern.DAILY, restored!!.pattern)
        assertEquals(true, restored.isRollingInterval)
    }

    @Test
    fun frequency_cyclicalRoundTrips() {
        val freq = Frequency(
            pattern = FrequencyPattern.CYCLICAL,
            cycleActiveDays = 21,
            cycleRestDays = 7
        )
        val json = converters.fromFrequency(freq)
        val restored = converters.toFrequency(json)
        assertNotNull(restored)
        assertEquals(FrequencyPattern.CYCLICAL, restored!!.pattern)
        assertEquals(21, restored.cycleActiveDays)
        assertEquals(7, restored.cycleRestDays)
    }

    @Test
    fun frequency_asNeededWithIntervalRoundTrips() {
        val freq = Frequency(
            pattern = FrequencyPattern.AS_NEEDED,
            asNeededIntervalHours = 6,
            asNeededNotifyEligible = false
        )
        val json = converters.fromFrequency(freq)
        val restored = converters.toFrequency(json)
        assertNotNull(restored)
        assertEquals(FrequencyPattern.AS_NEEDED, restored!!.pattern)
        assertEquals(6, restored.asNeededIntervalHours)
        assertEquals(false, restored.asNeededNotifyEligible)
    }

    @Test
    fun frequency_legacyJsonWithoutRollingIntervalDefaultsToFalse() {
        val legacyJson = """{"pattern":"DAILY"}"""
        val restored = converters.toFrequency(legacyJson)
        assertNotNull(restored)
        assertEquals(false, restored!!.isRollingInterval)
    }

    @Test
    fun frequency_nullRoundTrips() {
        assertNull(converters.fromFrequency(null))
        assertNull(converters.toFrequency(null))
    }

    @Test
    fun frequency_invalidJsonDefaultsToDaily() {
        val restored = converters.toFrequency("not a json")
        assertNotNull(restored)
        assertEquals(FrequencyPattern.DAILY, restored!!.pattern)
    }

    // ───────────────────────────────────────────────────────────────
    // 6. Map<String, Double>? ⟷ String? (custom dosages)
    // ───────────────────────────────────────────────────────────────

    @Test
    fun customDosages_roundTrips() {
        val map = mapOf("08:00" to 25.5, "14:00" to 12.0, "21:30" to 50.0)
        val json = converters.fromCustomDosagesMap(map)
        assertNotNull(json)
        val restored = converters.toCustomDosagesMap(json)
        assertNotNull(restored)
        assertEquals(3, restored!!.size)
        assertEquals(25.5, restored["08:00"]!!, 0.001)
        assertEquals(12.0, restored["14:00"]!!, 0.001)
        assertEquals(50.0, restored["21:30"]!!, 0.001)
    }

    @Test
    fun customDosages_emptyMap() {
        val map = emptyMap<String, Double>()
        val json = converters.fromCustomDosagesMap(map)
        val restored = converters.toCustomDosagesMap(json)
        // Empty JSON object "{}" should parse to empty map
        assertNotNull(restored)
        assertEquals(0, restored!!.size)
    }

    @Test
    fun customDosages_nullAndEmptyStringHandling() {
        assertNull(converters.fromCustomDosagesMap(null))
        assertNull(converters.toCustomDosagesMap(null))
        assertNull(converters.toCustomDosagesMap(""))
    }

    @Test
    fun customDosages_invalidJsonReturnsNull() {
        assertNull(converters.toCustomDosagesMap("invalid json"))
    }

    // ───────────────────────────────────────────────────────────────
    // 7. Enum converters (all primitive enums)
    // ───────────────────────────────────────────────────────────────

    @Test
    fun gender_roundTrips() {
        Gender.values().forEach { gender ->
            assertEquals(gender, converters.toGender(converters.fromGender(gender)))
        }
    }

    @Test
    fun dosageUnit_roundTrips() {
        DosageUnit.values().forEach { unit ->
            assertEquals(unit, converters.toDosageUnit(converters.fromDosageUnit(unit)))
        }
    }

    @Test
    fun medicationStatus_roundTrips() {
        MedicationStatus.values().forEach { status ->
            assertEquals(status, converters.toMedicationStatus(converters.fromMedicationStatus(status)))
        }
    }

    @Test
    fun theme_roundTrips() {
        Theme.values().forEach { theme ->
            assertEquals(theme, converters.toTheme(converters.fromTheme(theme)))
        }
    }

    @Test
    fun timeFormat_roundTrips() {
        TimeFormat.values().forEach { tf ->
            assertEquals(tf, converters.toTimeFormat(converters.fromTimeFormat(tf)))
        }
    }

    @Test
    fun language_roundTrips() {
        Language.values().forEach { lang ->
            assertEquals(lang, converters.toLanguage(converters.fromLanguage(lang)))
        }
    }

    @Test
    fun language_invalidStringDefaultsToSystem() {
        assertEquals(Language.SYSTEM, converters.toLanguage("UNKNOWN_LANG"))
    }

    @Test
    fun pillShape_roundTrips() {
        PillShape.values().forEach { shape ->
            assertEquals(shape, converters.toPillShape(converters.fromPillShape(shape)))
        }
    }

    @Test
    fun pillShape_nullDefaultsToRound() {
        assertEquals(PillShape.ROUND, converters.toPillShape(null))
    }

    @Test
    fun pillShape_invalidStringDefaultsToRound() {
        assertEquals(PillShape.ROUND, converters.toPillShape("NONEXISTENT"))
    }

    @Test
    fun converters_caseInsensitiveAndLegacyFallbacks() {
        // Guard: Verify case-insensitive parsing and resilient defaults across all enum converters (#BUG-CONVERTER-ENUM-FALLBACK)
        assertEquals(Theme.DARK, converters.toTheme("dark"))
        assertEquals(Theme.LIGHT, converters.toTheme("light"))
        assertEquals(Theme.SYSTEM, converters.toTheme("system"))
        assertEquals(Theme.SYSTEM, converters.toTheme("UNKNOWN_THEME"))

        assertEquals(TimeFormat.HOUR_24, converters.toTimeFormat("hour_24"))
        assertEquals(TimeFormat.HOUR_12, converters.toTimeFormat("hour_12"))
        assertEquals(TimeFormat.HOUR_12, converters.toTimeFormat("INVALID_FORMAT"))

        assertEquals(Gender.MALE, converters.toGender("male"))
        assertEquals(Gender.FEMALE, converters.toGender("female"))
        assertEquals(Gender.DO_NOT_SPECIFY, converters.toGender("do_not_specify"))
        assertEquals(Gender.DO_NOT_SPECIFY, converters.toGender("UNKNOWN_GENDER"))

        assertEquals(MedicationStatus.TAKEN_ON_TIME, converters.toMedicationStatus("taken_on_time"))
        assertEquals(MedicationStatus.TAKEN_LATE, converters.toMedicationStatus("taken_late"))
        assertEquals(MedicationStatus.SKIPPED, converters.toMedicationStatus("skipped"))
        assertEquals(MedicationStatus.PENDING, converters.toMedicationStatus("pending"))
        assertEquals(MedicationStatus.PENDING, converters.toMedicationStatus("UNKNOWN_STATUS"))

        assertEquals(DosageUnit.TABLET, converters.toDosageUnit("tablet"))
        assertEquals(DosageUnit.CAPSULE, converters.toDosageUnit("capsule"))
        assertEquals(DosageUnit.TABLET, converters.toDosageUnit("UNKNOWN_UNIT"))

        assertEquals(com.example.dosezy.data.model.AlarmSound.GENTLE_CHIME, converters.toAlarmSound("gentle_chime"))
        assertEquals(com.example.dosezy.data.model.AlarmSound.SYSTEM_DEFAULT, converters.toAlarmSound("UNKNOWN_SOUND"))

        // Guard: Verify case-insensitive parsing and trimmed handling for PillShape
        assertEquals(PillShape.CAPSULE, converters.toPillShape("capsule"))
        assertEquals(PillShape.OVAL, converters.toPillShape("oval"))
        assertEquals(PillShape.ROUND, converters.toPillShape("  round  "))
        assertEquals(PillShape.ROUND, converters.toPillShape("UNKNOWN_SHAPE"))

        // Guard: Verify case-insensitive pattern parsing in Frequency JSON converter
        val everyXDaysJson = """{"pattern": "every_x_days", "intervalDays": 3}"""
        val parsedEveryXDays = converters.toFrequency(everyXDaysJson)
        assertNotNull(parsedEveryXDays)
        assertEquals(FrequencyPattern.EVERY_X_DAYS, parsedEveryXDays!!.pattern)
        assertEquals(3, parsedEveryXDays.intervalDays)

        val weeklyJson = """{"pattern": "weekly", "daysPerWeek": 4}"""
        val parsedWeekly = converters.toFrequency(weeklyJson)
        assertNotNull(parsedWeekly)
        assertEquals(FrequencyPattern.WEEKLY, parsedWeekly!!.pattern)

        // Guard: Verify whitespace-padded parsing across all enum converters to prevent silent reset to defaults (#BUG-CONVERTER-ENUM-FALLBACK)
        assertEquals(Theme.DARK, converters.toTheme("  dark  "))
        assertEquals(TimeFormat.HOUR_24, converters.toTimeFormat("  hour_24  "))
        assertEquals(Gender.FEMALE, converters.toGender("  female  "))
        assertEquals(MedicationStatus.TAKEN_ON_TIME, converters.toMedicationStatus("  taken_on_time  "))
        assertEquals(DosageUnit.CAPSULE, converters.toDosageUnit("  capsule  "))
        assertEquals(Language.ARABIC, converters.toLanguage("  arabic  "))
        assertEquals(Language.SYSTEM, converters.toLanguage("UNKNOWN_LANGUAGE"))
        assertEquals(com.example.dosezy.data.model.AlarmSound.GENTLE_CHIME, converters.toAlarmSound("  gentle_chime  "))

        // Guard: Verify ReminderType Room conversion round-trips, null safety, and case-insensitivity (#111)
        assertEquals("ALARM", converters.fromReminderType(com.example.dosezy.data.model.ReminderType.ALARM))
        assertEquals("NOTIFICATION", converters.fromReminderType(com.example.dosezy.data.model.ReminderType.NOTIFICATION))
        assertNull(converters.fromReminderType(null))

        assertEquals(com.example.dosezy.data.model.ReminderType.ALARM, converters.toReminderType("alarm"))
        assertEquals(com.example.dosezy.data.model.ReminderType.NOTIFICATION, converters.toReminderType("notification"))
        assertEquals(com.example.dosezy.data.model.ReminderType.ALARM, converters.toReminderType("ALARM"))
        assertEquals(com.example.dosezy.data.model.ReminderType.NOTIFICATION, converters.toReminderType("  NOTIFICATION  "))
        assertNull(converters.toReminderType(null))
        assertNull(converters.toReminderType(""))
        assertNull(converters.toReminderType("UNKNOWN_REMINDER_TYPE"))
    }

    @Test
    fun toCustomDosagesMap_resilientToCorruptedOrNonNumericEntries() {
        // Guard: Verify corrupt, string, or negative slot entries do not discard valid slot entries (#BUG-CONVERTER-CUSTOM-DOSAGE-ROBUST)
        val json = """{"08:00": 20.0, "12:00": "corrupted", "16:00": -5.0, "20:00": 10.0}"""
        val map = converters.toCustomDosagesMap(json)
        assertNotNull(map)
        assertEquals(2, map!!.size)
        assertEquals(20.0, map["08:00"]!!, 0.001)
        assertEquals(10.0, map["20:00"]!!, 0.001)
        assertFalse(map.containsKey("12:00"))
        assertFalse(map.containsKey("16:00"))
    }

    @Test
    fun enumConverters_underTurkishLocale_parseLowercaseIWithoutDottedIBug() {
        val originalLocale = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale("tr", "TR"))
            assertEquals(Language.ITALIAN, converters.toLanguage("italian"))
            assertEquals(Language.HINDI, converters.toLanguage("hindi"))
            assertEquals(com.example.dosezy.data.model.PillShape.INHALER, converters.toPillShape("inhaler"))
            assertEquals(com.example.dosezy.data.model.ReminderType.NOTIFICATION, converters.toReminderType("notification"))
            assertEquals(FrequencyPattern.DAILY, converters.toFrequency("""{"pattern":"daily"}""")?.pattern)
            assertEquals(MedicationStatus.TAKEN_ON_TIME, converters.toMedicationStatus("taken_on_time"))
            assertEquals(DosageUnit.CAPSULE, converters.toDosageUnit("capsule"))
        } finally {
            java.util.Locale.setDefault(originalLocale)
        }
    }
}

