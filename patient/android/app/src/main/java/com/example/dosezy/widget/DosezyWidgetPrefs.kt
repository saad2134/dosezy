/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.widget

import android.content.Context

/**
 * SharedPreferences storage managing the associated profile/user ID for each home screen widget instance.
 */
object DosezyWidgetPrefs {
    private const val PREFS_NAME = "com.example.dosezy.widget.DosezyWidgetPrefs"
    private const val PREF_PREFIX_KEY = "appwidget_user_"
    const val ACTIVE_PROFILE_ID = "ACTIVE_PROFILE"

    fun saveWidgetProfile(context: Context, appWidgetId: Int, userId: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(PREF_PREFIX_KEY + appWidgetId, userId)
            .apply()
    }

    fun getWidgetProfile(context: Context, appWidgetId: Int): String {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_PREFIX_KEY + appWidgetId, ACTIVE_PROFILE_ID) ?: ACTIVE_PROFILE_ID
    }

    fun deleteWidgetProfile(context: Context, appWidgetId: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(PREF_PREFIX_KEY + appWidgetId)
            .apply()
    }

    // Guard: Only update ACTIVE_PROFILE_ID theme when updating the active profile to prevent non-active profiles from corrupting the active profile widget theme
    fun saveWidgetProfileTheme(context: Context, userId: String, theme: String, isCurrentProfile: Boolean = false) {
        val editor = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        editor.putString("profile_theme_" + userId, theme)
        if (userId == ACTIVE_PROFILE_ID || isCurrentProfile) {
            editor.putString("profile_theme_" + ACTIVE_PROFILE_ID, theme)
        }
        editor.apply()
    }

    fun getWidgetProfileTheme(context: Context, userId: String): String? {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("profile_theme_" + userId, null)
    }

    // Guard: Mirror per-profile Strong Borders mode into widget prefs so widget binder never queries SQLite
    fun saveWidgetProfileStrongBorders(context: Context, userId: String, enabled: Boolean, isCurrentProfile: Boolean = false) {
        val editor = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        editor.putBoolean("profile_strong_borders_" + userId, enabled)
        if (userId == ACTIVE_PROFILE_ID || isCurrentProfile) {
            editor.putBoolean("profile_strong_borders_" + ACTIVE_PROFILE_ID, enabled)
        }
        editor.apply()
    }

    fun getWidgetProfileStrongBorders(context: Context, userId: String): Boolean? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = "profile_strong_borders_" + userId
        return if (prefs.contains(key)) prefs.getBoolean(key, false) else null
    }

    fun saveAppWidgetUser(context: Context, appWidgetId: Int, userId: String) {
        saveWidgetProfile(context, appWidgetId, userId)
    }

    fun getAppWidgetUser(context: Context, appWidgetId: Int): String? {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_PREFIX_KEY + appWidgetId, null)
    }

    // Guard: Remove orphaned widget profile theme and border entries when a profile is deleted to prevent shared preference bloat
    fun deleteWidgetProfileTheme(context: Context, userId: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove("profile_theme_" + userId)
            .remove("profile_strong_borders_" + userId)
            .apply()
    }

    // Guard: Unbind widget instances and delete theme/border preferences when a profile is deleted to prevent SharedPreferences leaks and stale bindings
    fun deleteWidgetPreferencesForUser(context: Context, userId: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        editor.remove("profile_theme_" + userId)
        editor.remove("profile_strong_borders_" + userId)
        prefs.all.forEach { (key, value) ->
            if (key.startsWith(PREF_PREFIX_KEY) && value == userId) {
                editor.remove(key)
            }
        }
        editor.commit()
    }

    // Guard: Reset widget instances bound to a deleted user back to ACTIVE_PROFILE_ID to prevent orphaned widget keys and theme desync
    fun resetWidgetsForDeletedUser(context: Context, deletedUserId: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        prefs.all.forEach { (key, value) ->
            if (key.startsWith(PREF_PREFIX_KEY) && value == deletedUserId) {
                editor.putString(key, ACTIVE_PROFILE_ID)
            }
        }
        editor.apply()
    }
}

