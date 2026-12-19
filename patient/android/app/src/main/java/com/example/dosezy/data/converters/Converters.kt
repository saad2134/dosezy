package com.example.dosezy.data.converters

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.room.TypeConverter
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.Gender
import com.example.dosezy.data.model.Language
import com.example.dosezy.data.model.MedicationForm
import com.example.dosezy.data.model.MedicationPhase
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.Theme
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.data.model.WeekendDays
import com.example.dosezy.data.model.normalizeArabicDigits
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class Converters {

    // Gender converters
    @TypeConverter
    fun fromGender(gender: Gender): String = gender.name

    // Guard: Prevent IllegalArgumentException crash on legacy, malformed, or whitespace-padded enum strings; normalize with Locale.ROOT (#BUG-CONVERTER-ENUM-FALLBACK)
    @TypeConverter
    fun toGender(gender: String): Gender = runCatching { enumValueOf<Gender>(gender.trim().uppercase(java.util.Locale.ROOT)) }.getOrDefault(Gender.DO_NOT_SPECIFY)

    // DosageUnit converters
    @TypeConverter
    fun fromDosageUnit(unit: DosageUnit): String = unit.name

    // Guard: Prevent IllegalArgumentException crash on legacy, malformed, or whitespace-padded enum strings; fallback to TABLET
    @TypeConverter
    fun toDosageUnit(unit: String): DosageUnit = runCatching { enumValueOf<DosageUnit>(unit.trim().uppercase(java.util.Locale.ROOT)) }.getOrDefault(DosageUnit.TABLET)

    // MedicationStatus converters
    @TypeConverter
    fun fromMedicationStatus(status: MedicationStatus): String = status.name

    // Guard: Prevent IllegalArgumentException crash on legacy, malformed, or whitespace-padded enum strings (#BUG-CONVERTER-ENUM-FALLBACK)
    @TypeConverter
    fun toMedicationStatus(status: String): MedicationStatus = runCatching { enumValueOf<MedicationStatus>(status.trim().uppercase(java.util.Locale.ROOT)) }.getOrDefault(MedicationStatus.PENDING)

    // LocalDateTime converters
    @RequiresApi(Build.VERSION_CODES.O)
    @TypeConverter
    fun fromLocalDateTime(dateTime: LocalDateTime?): Long? = dateTime?.atZone(java.time.ZoneOffset.UTC)?.toInstant()?.toEpochMilli()

    // Guard: Wrap Instant conversion in try/catch to prevent DateTimeException crashing Room queries on out-of-range epoch millis (#BUG-CONVERTER-RANGE)
    @RequiresApi(Build.VERSION_CODES.O)
    @TypeConverter
    fun toLocalDateTime(value: Long?): LocalDateTime? = value?.let {
        try {
            java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneOffset.UTC).toLocalDateTime()
        } catch (_: Exception) {
            null
        }
    }

    // LocalDate converters
    @RequiresApi(Build.VERSION_CODES.O)
    @TypeConverter
    fun fromLocalDate(date: LocalDate?): Long? = date?.atStartOfDay(java.time.ZoneOffset.UTC)?.toInstant()?.toEpochMilli()

    // Guard: Wrap Instant conversion in try/catch to prevent DateTimeException crashing Room queries on out-of-range epoch millis (#BUG-CONVERTER-RANGE)
    @RequiresApi(Build.VERSION_CODES.O)
    @TypeConverter
    fun toLocalDate(value: Long?): LocalDate? = value?.let { millis ->
        try {
            if (millis % 86400000L == 0L) {
                java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneOffset.UTC).toLocalDate()
            } else {
                // Legacy pre-v2.5.2 timestamp stored with ZoneId.systemDefault()
                java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
            }
        } catch (_: Exception) {
            null
        }
    }

    // LocalTime converters
    @RequiresApi(Build.VERSION_CODES.O)
    @TypeConverter
    fun fromLocalTime(time: LocalTime?): String? = time?.format(DateTimeFormatter.ISO_LOCAL_TIME)

    // Guard: Guard against empty strings and parse exceptions to prevent DateTimeParseException crashing Room queries on malformed time strings
    @RequiresApi(Build.VERSION_CODES.O)
    @TypeConverter
    fun toLocalTime(value: String?): LocalTime? = value?.takeIf { it.isNotBlank() }?.let {
        try {
            LocalTime.parse(it.trim(), DateTimeFormatter.ISO_LOCAL_TIME)
        } catch (_: Exception) {
            null
        }
    }

    // List<LocalTime> converters
    @RequiresApi(Build.VERSION_CODES.O)
    @TypeConverter
    fun fromLocalTimeList(times: List<LocalTime>?): String? {
        return times?.let { list ->
            val jsonArray = JSONArray()
            list.forEach { time ->
                jsonArray.put(time.format(DateTimeFormatter.ISO_LOCAL_TIME))
            }
            jsonArray.toString()
        }
    }

    // Guard: Return emptyList() for null/blank input because Medicine.scheduledTimes is non-nullable in Room schemas; prevents DAO NPE crashes
    @RequiresApi(Build.VERSION_CODES.O)
    @TypeConverter
    fun toLocalTimeList(value: String?): List<LocalTime> {
        if (value.isNullOrBlank()) return emptyList()
        return try {
            val jsonArray = JSONArray(value)
            val list = mutableListOf<LocalTime>()
            for (i in 0 until jsonArray.length()) {
                val timeString = jsonArray.optString(i)
                if (!timeString.isNullOrBlank()) {
                    try {
                        list.add(LocalTime.parse(timeString.trim(), DateTimeFormatter.ISO_LOCAL_TIME))
                    } catch (_: Exception) {
                        // Skip malformed individual time entries
                    }
                }
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    // PillShape converters
    @TypeConverter
    fun fromPillShape(shape: com.example.dosezy.data.model.PillShape?): String = (shape ?: com.example.dosezy.data.model.PillShape.ROUND).name

    // Guard: Prevent IllegalArgumentException fallback to ROUND on legacy, malformed, or lowercased pill shape strings
    @TypeConverter
    fun toPillShape(value: String?): com.example.dosezy.data.model.PillShape = try {
        if (value != null) com.example.dosezy.data.model.PillShape.valueOf(value.trim().uppercase(java.util.Locale.ROOT)) else com.example.dosezy.data.model.PillShape.ROUND
    } catch (_: Exception) {
        com.example.dosezy.data.model.PillShape.ROUND
    }

    @TypeConverter
    fun fromMedicationForm(form: MedicationForm?): String? = form?.name

    @TypeConverter
    fun toMedicationForm(value: String?): MedicationForm? = value?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
        runCatching { MedicationForm.valueOf(raw.uppercase(java.util.Locale.ROOT)) }.getOrNull()
    }

    // Frequency converters
    @TypeConverter
    fun fromFrequency(frequency: Frequency?): String? {
        return frequency?.let { freq ->
            val jsonObject = JSONObject()
            jsonObject.put("pattern", freq.pattern.name)
            freq.daysPerWeek?.let { jsonObject.put("daysPerWeek", it) }
            freq.daysPerMonth?.let { jsonObject.put("daysPerMonth", it) }
            freq.intervalHours?.let { jsonObject.put("intervalHours", it) }
            freq.intervalMinutes?.let { jsonObject.put("intervalMinutes", it) }
            freq.intervalDays?.let { jsonObject.put("intervalDays", it) }
            freq.intervalWeeks?.let { jsonObject.put("intervalWeeks", it) }
            freq.cycleActiveDays?.let { jsonObject.put("cycleActiveDays", it) }
            freq.cycleRestDays?.let { jsonObject.put("cycleRestDays", it) }
            freq.asNeededIntervalHours?.let { jsonObject.put("asNeededIntervalHours", it) }
            if (!freq.asNeededNotifyEligible) {
                jsonObject.put("asNeededNotifyEligible", false)
            }
            if (freq.isRollingInterval) {
                jsonObject.put("isRollingInterval", true)
            }
            freq.selectedDaysOfWeek?.let { days ->
                val arr = JSONArray()
                days.forEach { arr.put(it) }
                jsonObject.put("selectedDaysOfWeek", arr)
            }
            freq.selectedDaysOfMonth?.let { days ->
                val arr = JSONArray()
                days.forEach { arr.put(it) }
                jsonObject.put("selectedDaysOfMonth", arr)
            }
            jsonObject.toString()
        }
    }

    @TypeConverter
    fun toFrequency(value: String?): Frequency? {
        return if (value == null) {
            null
        } else {
            try {
                val jsonObject = JSONObject(value)
                // Guard: Trim and uppercase pattern with Locale.ROOT to prevent Turkish/Azerbaijani dotted-I fallback to DAILY
                val pattern = try {
                    FrequencyPattern.valueOf(jsonObject.getString("pattern").trim().uppercase(java.util.Locale.ROOT))
                } catch (_: Exception) {
                    FrequencyPattern.DAILY
                }
                val daysPerWeek = if (jsonObject.has("daysPerWeek") && !jsonObject.isNull("daysPerWeek")) jsonObject.getInt("daysPerWeek") else null
                val daysPerMonth = if (jsonObject.has("daysPerMonth") && !jsonObject.isNull("daysPerMonth")) jsonObject.getInt("daysPerMonth") else null
                val intervalHours = if (jsonObject.has("intervalHours") && !jsonObject.isNull("intervalHours")) jsonObject.getInt("intervalHours") else null
                val intervalMinutes = if (jsonObject.has("intervalMinutes") && !jsonObject.isNull("intervalMinutes")) jsonObject.getInt("intervalMinutes") else null
                val intervalDays = if (jsonObject.has("intervalDays") && !jsonObject.isNull("intervalDays")) jsonObject.getInt("intervalDays") else null
                val intervalWeeks = if (jsonObject.has("intervalWeeks") && !jsonObject.isNull("intervalWeeks")) jsonObject.getInt("intervalWeeks") else null
                val selectedDaysOfWeek = if (jsonObject.has("selectedDaysOfWeek") && !jsonObject.isNull("selectedDaysOfWeek")) {
                    val arr = jsonObject.getJSONArray("selectedDaysOfWeek")
                    (0 until arr.length()).map { arr.getInt(it) }
                } else null
                val selectedDaysOfMonth = if (jsonObject.has("selectedDaysOfMonth") && !jsonObject.isNull("selectedDaysOfMonth")) {
                    val arr = jsonObject.getJSONArray("selectedDaysOfMonth")
                    (0 until arr.length()).map { arr.getInt(it) }
                } else null
                val isRollingInterval = if (jsonObject.has("isRollingInterval") && !jsonObject.isNull("isRollingInterval")) jsonObject.getBoolean("isRollingInterval") else false
                val cycleActiveDays = if (jsonObject.has("cycleActiveDays") && !jsonObject.isNull("cycleActiveDays")) jsonObject.getInt("cycleActiveDays") else null
                val cycleRestDays = if (jsonObject.has("cycleRestDays") && !jsonObject.isNull("cycleRestDays")) jsonObject.getInt("cycleRestDays") else null
                val asNeededIntervalHours = if (jsonObject.has("asNeededIntervalHours") && !jsonObject.isNull("asNeededIntervalHours")) jsonObject.getInt("asNeededIntervalHours") else null
                val asNeededNotifyEligible = if (jsonObject.has("asNeededNotifyEligible") && !jsonObject.isNull("asNeededNotifyEligible")) jsonObject.getBoolean("asNeededNotifyEligible") else true
                Frequency(
                    pattern = pattern,
                    daysPerWeek = daysPerWeek,
                    daysPerMonth = daysPerMonth,
                    selectedDaysOfWeek = selectedDaysOfWeek,
                    selectedDaysOfMonth = selectedDaysOfMonth,
                    intervalHours = intervalHours,
                    intervalMinutes = intervalMinutes,
                    intervalDays = intervalDays,
                    intervalWeeks = intervalWeeks,
                    isRollingInterval = isRollingInterval,
                    cycleActiveDays = cycleActiveDays,
                    cycleRestDays = cycleRestDays,
                    asNeededIntervalHours = asNeededIntervalHours,
                    asNeededNotifyEligible = asNeededNotifyEligible
                )
            } catch (_: Exception) {
                Frequency(FrequencyPattern.DAILY)
            }
        }
    }


    @TypeConverter
    fun fromTheme(theme: Theme): String = theme.name

    // Guard: Prevent IllegalArgumentException crash on legacy, malformed, or whitespace-padded enum strings (#BUG-CONVERTER-ENUM-FALLBACK)
    @TypeConverter
    fun toTheme(themeString: String): Theme = runCatching { Theme.valueOf(themeString.trim().uppercase(java.util.Locale.ROOT)) }.getOrDefault(Theme.SYSTEM)

    @TypeConverter
    fun fromTimeFormat(timeFormat: TimeFormat): String = timeFormat.name

    // Guard: Prevent IllegalArgumentException crash on legacy, malformed, or whitespace-padded enum strings (#BUG-CONVERTER-ENUM-FALLBACK)
    @TypeConverter
    fun toTimeFormat(timeFormatString: String): TimeFormat = runCatching { TimeFormat.valueOf(timeFormatString.trim().uppercase(java.util.Locale.ROOT)) }.getOrDefault(TimeFormat.HOUR_12)

    @TypeConverter
    fun fromLanguage(language: Language): String = language.name

    // Guard: Trim whitespace before Locale.ROOT uppercase to prevent resetting user language to SYSTEM under Turkish/Azerbaijani locales
    @TypeConverter
    fun toLanguage(languageString: String): Language = try {
        Language.valueOf(languageString.trim().uppercase(java.util.Locale.ROOT))
    } catch (e: Exception) {
        Language.SYSTEM
    }

    @TypeConverter
    fun fromAlarmSound(alarmSound: com.example.dosezy.data.model.AlarmSound): String = alarmSound.name

    // Guard: Trim whitespace before Locale.ROOT uppercase to prevent resetting user alarm sound on padded strings
    @TypeConverter
    fun toAlarmSound(alarmSoundString: String): com.example.dosezy.data.model.AlarmSound = try {
        com.example.dosezy.data.model.AlarmSound.valueOf(alarmSoundString.trim().uppercase(java.util.Locale.ROOT))
    } catch (_: Exception) {
        com.example.dosezy.data.model.AlarmSound.SYSTEM_DEFAULT
    }

    // Map<String, Double> converters for per-time custom dosages (e.g. {"08:00": 20.0, "20:00": 10.0})
    @TypeConverter
    fun fromCustomDosagesMap(map: Map<String, Double>?): String? {
        if (map == null) return null
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        return obj.toString()
    }

    // Guard: Parse each custom dosage entry defensively with optDouble so a single corrupt or non-numeric slot does not discard all valid dosages (#BUG-CONVERTER-CUSTOM-DOSAGE-ROBUST)
    @TypeConverter
    fun toCustomDosagesMap(value: String?): Map<String, Double>? {
        if (value.isNullOrEmpty()) return null
        return try {
            val map = mutableMapOf<String, Double>()
            val obj = JSONObject(value)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val rawKey = keys.next()
                val normalizedKey = rawKey.normalizeArabicDigits()
                val dosage = obj.optDouble(rawKey, Double.NaN)
                if (!dosage.isNaN() && !dosage.isInfinite() && dosage > 0.0) {
                    map[normalizedKey] = dosage
                }
            }
            map
        } catch (_: Exception) {
            null
        }
    }

    // ReminderType converters (#111)
    @TypeConverter
    fun fromReminderType(reminderType: com.example.dosezy.data.model.ReminderType?): String? = reminderType?.name

    @TypeConverter
    fun toReminderType(value: String?): com.example.dosezy.data.model.ReminderType? = try {
        if (!value.isNullOrBlank()) com.example.dosezy.data.model.ReminderType.valueOf(value.trim().uppercase(java.util.Locale.ROOT)) else null
    } catch (_: Exception) {
        null
    }

    // NotificationIconStyle converters (#184)
    @TypeConverter
    fun fromNotificationIconStyle(style: com.example.dosezy.data.model.NotificationIconStyle): String = style.name

    // Guard: Normalize with Locale.ROOT and fallback to DEFAULT so corrupted or Turkish-locale strings never crash queries (#184)
    @TypeConverter
    fun toNotificationIconStyle(value: String?): com.example.dosezy.data.model.NotificationIconStyle = try {
        if (!value.isNullOrBlank()) {
            com.example.dosezy.data.model.NotificationIconStyle.valueOf(value.trim().uppercase(java.util.Locale.ROOT))
        } else {
            com.example.dosezy.data.model.NotificationIconStyle.DEFAULT
        }
    } catch (_: Exception) {
        com.example.dosezy.data.model.NotificationIconStyle.DEFAULT
    }

    // WeekendDays converters (#191)
    @TypeConverter
    fun fromWeekendDays(weekendDays: WeekendDays): String = weekendDays.name

    @TypeConverter
    fun toWeekendDays(value: String?): WeekendDays = try {
        if (!value.isNullOrBlank()) {
            WeekendDays.valueOf(value.trim().uppercase(java.util.Locale.ROOT))
        } else {
            WeekendDays.SYSTEM
        }
    } catch (_: Exception) {
        WeekendDays.SYSTEM
    }

    // List<MedicationPhase> converters for multi-phase treatment regimens (#132)
    @RequiresApi(Build.VERSION_CODES.O)
    @TypeConverter
    fun fromMedicationPhaseList(phases: List<MedicationPhase>?): String? {
        if (phases == null) return null
        val arr = JSONArray()
        phases.forEach { phase ->
            val obj = JSONObject()
            obj.put("phaseId", phase.phaseId)
            obj.put("phaseNumber", phase.phaseNumber)
            obj.put("startDate", phase.startDate.toString())
            phase.endDate?.let { obj.put("endDate", it.toString()) }
            phase.durationDays?.let { obj.put("durationDays", it) }
            fromFrequency(phase.frequency)?.let { obj.put("frequency", JSONObject(it)) }
            fromLocalTimeList(phase.scheduledTimes)?.let { obj.put("scheduledTimes", JSONArray(it)) }
            phase.weekendScheduledTimes?.takeIf { it.isNotEmpty() }?.let { wk ->
                fromLocalTimeList(wk)?.let { obj.put("weekendScheduledTimes", JSONArray(it)) }
            }
            obj.put("timesPerDay", phase.timesPerDay)
            obj.put("dosage", phase.dosage)
            fromCustomDosagesMap(phase.customDosages)?.let { obj.put("customDosages", JSONObject(it)) }
            arr.put(obj)
        }
        return arr.toString()
    }

    @RequiresApi(Build.VERSION_CODES.O)
    @TypeConverter
    fun toMedicationPhaseList(value: String?): List<MedicationPhase>? {
        if (value.isNullOrBlank()) return null
        return try {
            val arr = JSONArray(value)
            val result = mutableListOf<MedicationPhase>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val startStr = obj.optString("startDate", "")
                val startDate = runCatching { LocalDate.parse(startStr) }.getOrNull() ?: continue
                val endDate = obj.optString("endDate", "").takeIf { it.isNotBlank() }?.let {
                    runCatching { LocalDate.parse(it) }.getOrNull()
                }
                val durationDays = if (obj.has("durationDays") && !obj.isNull("durationDays")) {
                    obj.optInt("durationDays", 0).takeIf { it > 0 }
                } else null
                val frequency = if (obj.has("frequency") && !obj.isNull("frequency")) {
                    toFrequency(obj.optJSONObject("frequency")?.toString()) ?: Frequency(FrequencyPattern.DAILY)
                } else Frequency(FrequencyPattern.DAILY)
                val scheduledTimes = if (obj.has("scheduledTimes") && !obj.isNull("scheduledTimes")) {
                    toLocalTimeList(obj.optJSONArray("scheduledTimes")?.toString())
                } else listOf(LocalTime.of(8, 0))
                val weekendScheduledTimes = if (obj.has("weekendScheduledTimes") && !obj.isNull("weekendScheduledTimes")) {
                    toLocalTimeList(obj.optJSONArray("weekendScheduledTimes")?.toString()).takeIf { it.isNotEmpty() }
                } else null
                val timesPerDay = obj.optInt("timesPerDay", scheduledTimes.size).coerceAtLeast(0)
                val dosage = obj.optDouble("dosage", 1.0).takeIf { !it.isNaN() && !it.isInfinite() && it >= 0.0 } ?: 1.0
                val customDosages = if (obj.has("customDosages") && !obj.isNull("customDosages")) {
                    toCustomDosagesMap(obj.optJSONObject("customDosages")?.toString())?.takeIf { it.isNotEmpty() }
                } else null
                result.add(
                    MedicationPhase(
                        phaseId = obj.optString("phaseId", "").ifBlank { java.util.UUID.randomUUID().toString() },
                        phaseNumber = obj.optInt("phaseNumber", i + 1).coerceAtLeast(1),
                        startDate = startDate,
                        endDate = endDate,
                        durationDays = durationDays,
                        frequency = frequency,
                        scheduledTimes = scheduledTimes,
                        timesPerDay = timesPerDay,
                        dosage = dosage,
                        customDosages = customDosages,
                        weekendScheduledTimes = weekendScheduledTimes
                    )
                )
            }
            if (result.isEmpty()) null else result
        } catch (_: Exception) {
            null
        }
    }
}