/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.data.repository

import android.content.Context
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.ui.screens.home.HomeScheduleSlotGroup
import org.json.JSONArray
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

/**
 * In-memory scroll snapshot retained for the active application session per screen and profile.
 */
data class SessionScrollPosition(
    val firstVisibleItemIndex: Int,
    val firstVisibleItemScrollOffset: Int
)

/**
 * In-memory per-session scroll store isolated by (screenKey, userId) so navigating across
 * bottom tabs, subscreens, and system back preserves each page's viewport until app close (#203).
 */
class SessionScrollStore {
    private val positions = mutableMapOf<String, SessionScrollPosition>()

    fun save(screenKey: String, userId: String, firstVisibleItemIndex: Int, firstVisibleItemScrollOffset: Int) {
        positions["$screenKey|$userId"] = SessionScrollPosition(
            firstVisibleItemIndex = firstVisibleItemIndex.coerceAtLeast(0),
            firstVisibleItemScrollOffset = firstVisibleItemScrollOffset.coerceAtLeast(0)
        )
    }

    fun get(screenKey: String, userId: String): SessionScrollPosition? {
        return positions["$screenKey|$userId"]
    }

    fun clearForUser(userId: String) {
        val suffix = "|$userId"
        positions.keys.removeAll { it.endsWith(suffix) }
    }
}

/**
 * Handles persistence of collapsed Home time-slot groups per profile alongside pure state
 * reconciliation helpers for cold-open restoration and smart untaken-slot anchoring.
 */
object HomeRollupPreferences {
    private const val PREFS_NAME = "home_rollup_prefs"
    private const val KEY_COLLAPSED_SLOTS = "collapsed_slots_"

    fun formatCanonicalSlotKey(date: LocalDate, time: LocalTime): String {
        return String.format(Locale.ROOT, "%s|%02d:%02d", date.toString(), time.hour, time.minute)
    }

    fun isUntakenStatus(status: MedicationStatus): Boolean {
        return status == MedicationStatus.PENDING || status == MedicationStatus.MISSED
    }

    fun groupHasUntakenDoses(group: HomeScheduleSlotGroup): Boolean {
        return group.entries.any { isUntakenStatus(it.scheduleEntry.status) }
    }

    fun countUntakenDosesBySlot(groups: List<HomeScheduleSlotGroup>): Map<String, Int> {
        return groups.associate { group ->
            group.canonicalKey to group.entries.count { isUntakenStatus(it.scheduleEntry.status) }
        }
    }

    /**
     * Rebuilds the initial in-session collapsed slot set when the app reopens.
     * Completed (taken/skipped) groups preserve persisted collapse state, while any group containing
     * untaken/unskipped (PENDING or MISSED) doses is forced open.
     */
    fun resolveInitialCollapsedSlotsOnRestore(
        persistedKeys: Set<String>,
        groups: List<HomeScheduleSlotGroup>
    ): Set<String> {
        if (persistedKeys.isEmpty()) return emptySet()
        // Guard: Expand any group with pending or missed doses on reopen even if collapsed in an earlier session (#203)
        val untakenGroupKeys = groups
            .filter { groupHasUntakenDoses(it) }
            .flatMap { listOf(it.canonicalKey, it.slotKey) }
            .toSet()
        val legacyToCanonical = groups.associate { it.slotKey to it.canonicalKey }
        return persistedKeys
            .map { legacyToCanonical[it] ?: it }
            .filterNot { it in untakenGroupKeys }
            .toSet()
    }

    /**
     * Reconciles in-session collapsed slots when schedule entries mutate during the same session.
     * Newly added, edited, or undone untaken doses expand their target slot automatically, while
     * unchanged pending slots preserve any manual in-session collapses.
     */
    fun reconcileCollapsedSlotsOnDoseMutation(
        currentCollapsed: Set<String>,
        previousUntakenCounts: Map<String, Int>,
        groups: List<HomeScheduleSlotGroup>
    ): Set<String> {
        if (currentCollapsed.isEmpty()) return currentCollapsed
        val slotsToExpand = groups.mapNotNull { group ->
            val currentCount = group.entries.count { isUntakenStatus(it.scheduleEntry.status) }
            val previousCount = previousUntakenCounts[group.canonicalKey] ?: 0
            if (currentCount > previousCount) group.canonicalKey else null
        }.toSet()
        return if (slotsToExpand.isEmpty()) currentCollapsed else currentCollapsed - slotsToExpand
    }

    /**
     * Returns the index of the first slot containing at least one PENDING or MISSED dose,
     * or -1 if all visible slots are completed or none exist.
     */
    fun findFirstUntakenSlotIndex(groups: List<HomeScheduleSlotGroup>): Int {
        return groups.indexOfFirst { groupHasUntakenDoses(it) }
    }

    fun pruneStaleSlotKeys(keys: Set<String>, minRetainedDate: LocalDate): Set<String> {
        return keys.filter { key ->
            val datePrefix = key.substringBefore('|', "")
            val parsedDate = try {
                LocalDate.parse(datePrefix)
            } catch (_: Exception) {
                null
            }
            parsedDate == null || !parsedDate.isBefore(minRetainedDate)
        }.toSet()
    }

    fun getCollapsedSlots(
        context: Context,
        userId: String,
        today: LocalDate = LocalDate.now()
    ): Set<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString("$KEY_COLLAPSED_SLOTS$userId", null) ?: return emptySet()
        val parsed = try {
            val array = JSONArray(raw)
            buildSet {
                for (i in 0 until array.length()) {
                    val value = array.optString(i, "")
                    if (value.isNotBlank()) add(value)
                }
            }
        } catch (_: Exception) {
            emptySet()
        }
        return pruneStaleSlotKeys(parsed, today.minusDays(1))
    }

    fun setCollapsedSlots(
        context: Context,
        userId: String,
        slotKeys: Set<String>,
        today: LocalDate = LocalDate.now()
    ) {
        val pruned = pruneStaleSlotKeys(slotKeys, today.minusDays(1))
        val array = JSONArray()
        pruned.sorted().forEach { array.put(it) }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("$KEY_COLLAPSED_SLOTS$userId", array.toString())
            .apply()
    }

    fun clearPreferencesForUser(context: Context, userId: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove("$KEY_COLLAPSED_SLOTS$userId")
            .apply()
    }
}
