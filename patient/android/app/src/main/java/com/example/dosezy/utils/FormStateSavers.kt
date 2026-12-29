package com.example.dosezy.utils

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.snapshots.SnapshotStateMap
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Shared Compose [Saver] helpers and date-time resolution utilities so multi-step form wizards
 * preserve unsaved inputs and camera drafts across Activity recreation and process death.
 */
object FormStateSavers {

    val LocalTimeSaver: Saver<LocalTime, String> = Saver(
        save = { it.toString() },
        restore = { runCatching { LocalTime.parse(it) }.getOrDefault(LocalTime.of(8, 0)) }
    )

    val LocalDateSaver: Saver<LocalDate, String> = Saver(
        save = { it.toString() },
        restore = { runCatching { LocalDate.parse(it) }.getOrDefault(LocalDate.now()) }
    )

    // Guard: Serialize collections as non-null JSON strings instead of Compose listSaver(), which returns null on empty lists and causes mutableStateSaver() to restore null into non-null State (#CRASH-VALIDATE-FORM-NPE)
    val LocalTimeListSaver: Saver<List<LocalTime>, String> = Saver(
        save = { list ->
            JSONArray().apply {
                list.forEach { put(it.toString()) }
            }.toString()
        },
        restore = { raw ->
            runCatching {
                val arr = JSONArray(raw)
                (0 until arr.length()).mapNotNull { idx ->
                    runCatching { LocalTime.parse(arr.optString(idx, "")) }.getOrNull()
                }
            }.getOrDefault(emptyList())
        }
    )

    val IntListSaver: Saver<List<Int>, String> = Saver(
        save = { list ->
            JSONArray().apply {
                list.forEach { put(it) }
            }.toString()
        },
        restore = { raw ->
            runCatching {
                val arr = JSONArray(raw)
                List(arr.length()) { idx -> arr.getInt(idx) }
            }.getOrDefault(emptyList())
        }
    )

    val StringMapSaver: Saver<Map<String, String>, String> = Saver(
        save = { map ->
            JSONObject().apply {
                map.forEach { (k, v) -> put(k, v) }
            }.toString()
        },
        restore = { raw ->
            runCatching {
                val obj = JSONObject(raw)
                buildMap {
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        put(k, obj.optString(k, ""))
                    }
                }
            }.getOrDefault(emptyMap())
        }
    )

    val StringSnapshotListSaver: Saver<SnapshotStateList<String>, String> = Saver(
        save = { list ->
            JSONArray().apply {
                list.forEach { put(it) }
            }.toString()
        },
        restore = { raw ->
            mutableStateListOf<String>().apply {
                runCatching {
                    val arr = JSONArray(raw)
                    for (idx in 0 until arr.length()) {
                        add(arr.optString(idx, ""))
                    }
                }
            }
        }
    )

    val StringIntSnapshotMapSaver: Saver<SnapshotStateMap<String, Int>, String> = Saver(
        save = { map ->
            JSONObject().apply {
                map.forEach { (k, v) -> put(k, v) }
            }.toString()
        },
        restore = { raw ->
            mutableStateMapOf<String, Int>().apply {
                runCatching {
                    val obj = JSONObject(raw)
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        put(k, obj.optInt(k, 0))
                    }
                }
            }
        }
    )

    val StringBooleanSnapshotMapSaver: Saver<SnapshotStateMap<String, Boolean>, String> = Saver(
        save = { map ->
            JSONObject().apply {
                map.forEach { (k, v) -> put(k, v) }
            }.toString()
        },
        restore = { raw ->
            mutableStateMapOf<String, Boolean>().apply {
                runCatching {
                    val obj = JSONObject(raw)
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        put(k, obj.optBoolean(k, true))
                    }
                }
            }
        }
    )

    inline fun <reified E : Enum<E>> enumSnapshotMapSaver(defaultValue: E): Saver<SnapshotStateMap<String, E>, String> = Saver(
        save = { map ->
            JSONObject().apply {
                map.forEach { (k, v) -> put(k, v.name) }
            }.toString()
        },
        restore = { raw ->
            mutableStateMapOf<String, E>().apply {
                runCatching {
                    val obj = JSONObject(raw)
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val parsed = runCatching { enumValueOf<E>(obj.optString(k, "")) }.getOrDefault(defaultValue)
                        put(k, parsed)
                    }
                }
            }
        }
    )

    val StringMutableSetSaver: Saver<MutableSet<String>, String> = Saver(
        save = { set ->
            JSONArray().apply {
                set.forEach { put(it) }
            }.toString()
        },
        restore = { raw ->
            mutableSetOf<String>().apply {
                runCatching {
                    val arr = JSONArray(raw)
                    for (idx in 0 until arr.length()) {
                        add(arr.optString(idx, ""))
                    }
                }
            }
        }
    )

    inline fun <reified E : Enum<E>> enumSaver(defaultValue: E): Saver<E, String> = Saver(
        save = { it.name },
        restore = { name -> runCatching { enumValueOf<E>(name) }.getOrDefault(defaultValue) }
    )

    inline fun <reified E : Enum<E>> nullableEnumSaver(): Saver<E?, String> = Saver(
        save = { it?.name ?: "" },
        restore = { name -> if (name.isBlank()) null else runCatching { enumValueOf<E>(name) }.getOrNull() }
    )

    /**
     * Resolves a custom taken time against either the scheduled date or today's date when logging
     * an overnight dose across a midnight rollover (e.g., 23:30 scheduled taken at 00:15 next day).
     */
    fun resolveCustomDoseDateTime(
        scheduledDateTime: LocalDateTime,
        customTime: LocalTime,
        now: LocalDateTime = LocalDateTime.now(),
        selectedDateOverride: LocalDate? = null
    ): LocalDateTime {
        if (selectedDateOverride != null) {
            return selectedDateOverride.atTime(customTime)
        }
        val scheduledDate = scheduledDateTime.toLocalDate()
        val currentDate = now.toLocalDate()
        if (currentDate.isAfter(scheduledDate) &&
            customTime.isBefore(scheduledDateTime.toLocalTime()) &&
            !customTime.isAfter(now.toLocalTime())
        ) {
            return currentDate.atTime(customTime)
        }
        return scheduledDate.atTime(customTime)
    }

    /**
     * Validates PRN custom intake timestamps using minute precision for the current minute so
     * selecting the active clock minute on today's date stays valid while future minutes are rejected (#199).
     */
    fun isFuturePrnDateTime(
        candidate: LocalDateTime,
        now: LocalDateTime = LocalDateTime.now()
    ): Boolean = candidate.isAfter(now.withSecond(59).withNano(999_999_999))
}
