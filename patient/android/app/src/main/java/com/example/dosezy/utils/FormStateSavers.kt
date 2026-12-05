package com.example.dosezy.utils

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.snapshots.SnapshotStateList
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

    val LocalTimeListSaver: Saver<List<LocalTime>, Any> = listSaver(
        save = { list -> list.map { it.toString() } },
        restore = { saved ->
            saved.mapNotNull { runCatching { LocalTime.parse(it) }.getOrNull() }
                .ifEmpty { listOf(LocalTime.of(8, 0)) }
        }
    )

    val IntListSaver: Saver<List<Int>, Any> = listSaver(
        save = { it },
        restore = { it }
    )

    val StringMapSaver: Saver<Map<String, String>, Any> = listSaver(
        save = { map -> map.entries.flatMap { listOf(it.key, it.value) } },
        restore = { saved ->
            val result = mutableMapOf<String, String>()
            var i = 0
            while (i + 1 < saved.size) {
                result[saved[i]] = saved[i + 1]
                i += 2
            }
            result
        }
    )

    val StringSnapshotListSaver: Saver<SnapshotStateList<String>, Any> = listSaver(
        save = { it.toList() },
        restore = { saved -> mutableStateListOf<String>().apply { addAll(saved) } }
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
}
