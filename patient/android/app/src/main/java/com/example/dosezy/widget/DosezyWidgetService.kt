/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.example.dosezy.R
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.data.model.getLocalizedDosageDisplay
import com.example.dosezy.data.repository.MedicineOrderPreferences
import com.example.dosezy.utils.LocaleHelper
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

class DosezyWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val appWidgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        )
        val isDark = intent.getBooleanExtra("is_dark", false)
        val isStrongBorders = intent.getBooleanExtra("is_strong_borders", false)
        return DosezyRemoteViewsFactory(applicationContext, appWidgetId, isDark, isStrongBorders)
    }
}

class DosezyRemoteViewsFactory(
    private val context: Context,
    private val appWidgetId: Int,
    isDark: Boolean = false,
    isStrongBorders: Boolean = false
) : RemoteViewsService.RemoteViewsFactory {

    data class WidgetItem(
        val entryId: String,
        val timeLabel: String,
        val medName: String,
        val doseLabel: String,
        val userId: String
    )

    private data class WidgetSnapshot(
        val isDark: Boolean,
        val isStrongBorders: Boolean,
        val items: List<WidgetItem>
    )

    // Guard: Encapsulate isDark, isStrongBorders, and items into one volatile snapshot swapped atomically so binder reads never mismatch styling against list rows
    @Volatile
    private var snapshot: WidgetSnapshot = WidgetSnapshot(
        isDark = isDark,
        isStrongBorders = isStrongBorders,
        items = emptyList()
    )

    override fun onCreate() {}

    override fun onDataSetChanged() {
        val newItems = mutableListOf<WidgetItem>()
        var nextIsDark = snapshot.isDark
        var nextIsStrongBorders = snapshot.isStrongBorders
        try {
            val targetUserId = DosezyWidgetPrefs.getWidgetProfile(context, appWidgetId)
            nextIsDark = DosezyAppWidgetProvider.isWidgetDark(context, targetUserId)
            nextIsStrongBorders = DosezyAppWidgetProvider.isWidgetStrongBorders(context, targetUserId)
            kotlinx.coroutines.runBlocking {
                kotlinx.coroutines.withTimeoutOrNull(2500L) {
                    val db = DosezyDatabase.getInstance(context)
                    val users = db.userDao().getAllUsersDirect()
                    val user = if (targetUserId == DosezyWidgetPrefs.ACTIVE_PROFILE_ID) {
                        users.find { it.isCurrentUser } ?: users.firstOrNull()
                    } else {
                        users.find { it.userId == targetUserId } ?: users.find { it.isCurrentUser } ?: users.firstOrNull()
                    } ?: return@withTimeoutOrNull

                // Guard: Use user's selected locale and DateTimeFormatter directly to prevent timezone drift and incorrect language formatting on home widget
                val targetLocale = LocaleHelper.getLocale(user.language, context)
                val is24Hour = com.example.dosezy.utils.TimeFormatUtils.is24Hour(user.timeFormat, context)
                val timePattern = if (is24Hour) "HH:mm" else "h:mm a"
                val userTimeFormatter = DateTimeFormatter.ofPattern(timePattern, targetLocale)

                val today = LocalDate.now()
                val zoneUtc = ZoneOffset.UTC
                val startOfDay = today.atStartOfDay(zoneUtc).toInstant().toEpochMilli()
                val endOfDay = today.plusDays(1).atStartOfDay(zoneUtc).toInstant().toEpochMilli() - 1
                val next7Days = today.plusDays(7).atStartOfDay(zoneUtc).toInstant().toEpochMilli() - 1

                val todayEntries = db.scheduleDao().getScheduleForDateRangeDirect(user.userId, startOfDay, endOfDay)
                val userMeds = db.medicineDao().getMedicinesByUserDirect(user.userId)
                val activeMedIds = userMeds.filter { !it.isArchived }.map { it.medicineId }.toSet()
                // Guard: Exclude PRN doses and PENDING entries of archived medicines from RemoteViews list (#BUG-WIDGET-ARCHIVED)
                val scheduledToday = todayEntries.filter {
                    !it.entryId.startsWith("PRN_") &&
                        (it.status != MedicationStatus.PENDING || it.medicineId in activeMedIds)
                }
                val sortMode = MedicineOrderPreferences.getSortMode(context, user.userId)
                val customOrder = MedicineOrderPreferences.getCustomOrder(context, user.userId)
                val sortedMeds = MedicineOrderPreferences.sortMedicines(userMeds, sortMode, customOrder)
                val medOrderMap = sortedMeds.mapIndexed { index, med -> med.medicineId to index }.toMap()
                val medicines = userMeds.associateBy { it.medicineId }

                // Guard: Sort intra-slot pending doses according to user's custom medicine sequence and sorting mode to match in-app roster ordering (#120)
                val todayPending = scheduledToday.filter { it.status == MedicationStatus.PENDING }.sortedWith(
                    compareBy(
                        { it.scheduledDateTime },
                        { medOrderMap[it.medicineId] ?: Int.MAX_VALUE },
                        { medicines[it.medicineId]?.medicationName?.lowercase() ?: "" }
                    )
                )

                val displayEntries: List<ScheduleEntry>
                if (todayPending.isNotEmpty()) {
                    displayEntries = todayPending
                } else if (scheduledToday.isNotEmpty()) {
                    displayEntries = emptyList()
                } else {
                    val upcomingEntries = db.scheduleDao().getScheduleForDateRangeDirect(user.userId, startOfDay, next7Days)
                    // Guard: Sort intra-slot upcoming doses according to user's custom medicine sequence and sorting mode, excluding archived meds
                    displayEntries = upcomingEntries.filter {
                        !it.entryId.startsWith("PRN_") &&
                            it.medicineId in activeMedIds &&
                            it.status == MedicationStatus.PENDING &&
                            (it.scheduledDateTime.isAfter(LocalDateTime.now()) || it.scheduledDateTime.toLocalDate() == today)
                    }.sortedWith(
                        compareBy(
                            { it.scheduledDateTime },
                            { medOrderMap[it.medicineId] ?: Int.MAX_VALUE },
                            { medicines[it.medicineId]?.medicationName?.lowercase() ?: "" }
                        )
                    )
                }

                // Guard: Wrap context in user profile's chosen language to ensure widget strings and labels match profile locale (#BUG-WIDGET-LOCALE)
                val localizedContext = LocaleHelper.updateContextLocale(context, user.language)
                val tomorrowLabel = localizedContext.getString(R.string.widget_tomorrow)
                fun formatTimeLabel(entry: ScheduleEntry): String {
                    val itemDate = entry.scheduledDateTime.toLocalDate()
                    val formattedTime = entry.scheduledDateTime.format(userTimeFormatter)
                    return when (itemDate) {
                        today -> formattedTime
                        today.plusDays(1) -> "${tomorrowLabel.trim()} $formattedTime"
                        else -> {
                            val dayName = itemDate.dayOfWeek.getDisplayName(TextStyle.SHORT, targetLocale)
                            "$dayName $formattedTime"
                        }
                    }
                }

                displayEntries.forEach { entry ->
                    val med = medicines[entry.medicineId]
                    // Guard: Use localizedContext + full scheduledDateTime so widget units translate cleanly and preserve multi-phase/DOW dosage fallback
                    val doseStr = if (med != null) {
                        med.getLocalizedDosageDisplay(
                            context = localizedContext,
                            time = entry.scheduledDateTime.toLocalTime(),
                            dosageOverride = entry.dosage,
                            dateTime = entry.scheduledDateTime
                        )
                    } else ""
                    newItems.add(
                        WidgetItem(
                            entryId = entry.entryId,
                            timeLabel = formatTimeLabel(entry),
                            medName = med?.medicationName ?: localizedContext.getString(R.string.nav_medicines),
                            doseLabel = doseStr,
                            userId = user.userId
                        )
                    )
                }
            }
        }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        snapshot = WidgetSnapshot(
            isDark = nextIsDark,
            isStrongBorders = nextIsStrongBorders,
            items = newItems
        )
    }

    override fun onDestroy() {
        snapshot = WidgetSnapshot(
            isDark = snapshot.isDark,
            isStrongBorders = snapshot.isStrongBorders,
            items = emptyList()
        )
    }

    override fun getCount(): Int = snapshot.items.size

    override fun getViewAt(position: Int): RemoteViews? {
        val currentSnapshot = snapshot
        if (position !in currentSnapshot.items.indices) return null
        val item = currentSnapshot.items[position]

        val styleRes = DosezyAppWidgetProvider.resolveWidgetResources(
            isDark = currentSnapshot.isDark,
            isStrongBorders = currentSnapshot.isStrongBorders
        )
        val views = RemoteViews(context.packageName, styleRes.itemLayoutId)
        views.setInt(R.id.widget_item_card, "setBackgroundResource", styleRes.itemCardBackgroundId)
        views.setInt(R.id.widget_item_time, "setBackgroundResource", styleRes.itemTimeBackgroundId)
        views.setTextViewText(R.id.widget_item_time, item.timeLabel)
        views.setTextViewText(R.id.widget_item_name, item.medName)
        views.setTextViewText(R.id.widget_item_dose, item.doseLabel)

        // Fill-in intent for item click
        // Guard: Route tapping widget item directly to Home daily checklist focused on this dose card (#137)
        val fillInIntent = Intent().apply {
            putExtra("switch_to_user_id", item.userId)
            putExtra("fragment", "home")
            putExtra("target_entry_id", item.entryId)
            putExtra("target_time", item.timeLabel)
        }
        views.setOnClickFillInIntent(R.id.widget_item_root, fillInIntent)

        return views
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 2

    override fun getItemId(position: Int): Long = (position + if (snapshot.isDark) 10000 else 0).toLong()

    override fun hasStableIds(): Boolean = false
}
