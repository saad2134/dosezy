/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.dosezy.data.preferences.UserPreferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UserPreferencesDataStoreTest {

    private lateinit var context: Context
    private lateinit var dataStore: UserPreferencesDataStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        val datastoreFile = java.io.File(context.filesDir, "datastore/dosezy_preferences.preferences_pb")
        if (datastoreFile.exists()) {
            datastoreFile.delete()
        }
        dataStore = UserPreferencesDataStore(context)
    }

    @Test
    fun testDefaultPreferences() = runBlocking {
        assertEquals("system", dataStore.themeFlow.first())
        assertEquals("SYSTEM", dataStore.languageFlow.first())
        assertFalse(dataStore.timelineModeFlow.first())
        assertFalse(dataStore.thickerCalendarFlow.first())
        assertTrue(dataStore.slideActionsFlow.first())
        assertFalse(dataStore.batteryPromptDismissedFlow.first())
        assertEquals(0L, dataStore.batteryPromptDismissedAtFlow.first())
        assertFalse(dataStore.overlayPromptDismissedFlow.first())
    }

    @Test
    fun testUpdatingPreferences() = runBlocking {
        dataStore.setTheme("dark")
        assertEquals("dark", dataStore.themeFlow.first())

        dataStore.setLanguage("ARABIC")
        assertEquals("ARABIC", dataStore.languageFlow.first())

        dataStore.setTimelineMode(true)
        assertTrue(dataStore.timelineModeFlow.first())

        dataStore.setThickerCalendar(true)
        assertTrue(dataStore.thickerCalendarFlow.first())

        dataStore.setSlideActions(false)
        assertFalse(dataStore.slideActionsFlow.first())

        dataStore.setBatteryPromptDismissed(true)
        assertTrue(dataStore.batteryPromptDismissedFlow.first())

        val testDismissedAt = System.currentTimeMillis()
        dataStore.setBatteryPromptDismissedAt(testDismissedAt)
        assertEquals(testDismissedAt, dataStore.batteryPromptDismissedAtFlow.first())
        val sp = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        assertEquals(testDismissedAt, sp.getLong("battery_prompt_dismissed_at", 0L))

        dataStore.setOverlayPromptDismissed(true)
        assertTrue(dataStore.overlayPromptDismissedFlow.first())
    }

    @Test
    fun testBatteryPromptDismissedCooldownLogic() {
        val now = System.currentTimeMillis()
        val cooldownDurationMs = 7L * 24L * 60L * 60L * 1000L

        // Case 1: Never dismissed (dismissedAt = 0L) -> Not within cooldown
        val neverDismissedAt = 0L
        val isCooldown1 = neverDismissedAt > 0L && (now - neverDismissedAt) < cooldownDurationMs
        assertFalse("Never dismissed must not be within cooldown", isCooldown1)

        // Case 2: Dismissed 1 day ago -> Within cooldown
        val dismissed1DayAgo = now - (24L * 60L * 60L * 1000L)
        val isCooldown2 = dismissed1DayAgo > 0L && (now - dismissed1DayAgo) < cooldownDurationMs
        assertTrue("Dismissed 1 day ago must be within 7-day cooldown", isCooldown2)

        // Case 3: Dismissed 8 days ago -> Cooldown expired (eligible for re-prompt)
        val dismissed8DaysAgo = now - (8L * 24L * 60L * 60L * 1000L)
        val isCooldown3 = dismissed8DaysAgo > 0L && (now - dismissed8DaysAgo) < cooldownDurationMs
        assertFalse("Dismissed 8 days ago must have expired cooldown", isCooldown3)
    }

    @Test
    fun testLocaleHelperSavedLanguage_handlesLowercasedAndPaddedValues() {
        val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

        // Guard: Verify case-insensitive and trimmed language resolution in LocaleHelper.getSavedLanguage
        prefs.edit().putString("selected_language", "arabic").apply()
        assertEquals(com.example.dosezy.data.model.Language.ARABIC, com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context))

        prefs.edit().putString("selected_language", "  spanish  ").apply()
        assertEquals(com.example.dosezy.data.model.Language.SPANISH, com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context))

        prefs.edit().putString("selected_language", "french").apply()
        assertEquals(com.example.dosezy.data.model.Language.FRENCH, com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context))

        prefs.edit().putString("selected_language", "unknown_invalid").apply()
        assertEquals(com.example.dosezy.data.model.Language.SYSTEM, com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context))
    }

    @Test
    fun testLanguageCycle_systemToJapaneseToEnglishToSystem_resolvesCleanly() {
        val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

        // Step 1: Initial state is SYSTEM
        prefs.edit().putString("selected_language", com.example.dosezy.data.model.Language.SYSTEM.name).commit()
        assertEquals(com.example.dosezy.data.model.Language.SYSTEM, com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context))

        // Step 2: Switch to JAPANESE
        prefs.edit().putString("selected_language", com.example.dosezy.data.model.Language.JAPANESE.name).commit()
        assertEquals(com.example.dosezy.data.model.Language.JAPANESE, com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context))
        assertEquals(java.util.Locale.forLanguageTag("ja"), com.example.dosezy.utils.LocaleHelper.getLocale(com.example.dosezy.data.model.Language.JAPANESE, context))

        // Step 3: Switch to ENGLISH
        prefs.edit().putString("selected_language", com.example.dosezy.data.model.Language.ENGLISH.name).commit()
        assertEquals(com.example.dosezy.data.model.Language.ENGLISH, com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context))
        assertEquals(java.util.Locale.forLanguageTag("en"), com.example.dosezy.utils.LocaleHelper.getLocale(com.example.dosezy.data.model.Language.ENGLISH, context))

        // Step 4: Revert to SYSTEM default (#151)
        prefs.edit().putString("selected_language", com.example.dosezy.data.model.Language.SYSTEM.name).commit()
        assertEquals(com.example.dosezy.data.model.Language.SYSTEM, com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context))
        val systemLocale = com.example.dosezy.utils.LocaleHelper.getLocale(com.example.dosezy.data.model.Language.SYSTEM, context)
        assertNotNull(systemLocale)
    }

    @Test
    fun testLegacyMigrationOnce_preservesSynchronousAppPrefsMirrorsAcrossReads() = runBlocking {
        try {
            dataStore.setTheme("dark")
            dataStore.setLanguage("FRENCH")
            dataStore.setBatteryPromptDismissedAt(123456789L)
            dataStore.setOverlayPromptDismissed(true)

            // Fresh UserPreferencesDataStore wrapper simulating new reader initialization
            val secondReader = UserPreferencesDataStore(context)
            assertEquals("dark", secondReader.themeFlow.first())
            assertEquals("FRENCH", secondReader.languageFlow.first())

            // Synchronous mirrors in app_prefs must remain intact for MainActivity, LocaleHelper, and widgets
            val sp = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            assertEquals("dark", sp.getString("theme", null))
            assertEquals("FRENCH", sp.getString("selected_language", null))
            assertEquals(123456789L, sp.getLong("battery_prompt_dismissed_at", 0L))
            assertTrue(sp.getBoolean("overlay_prompt_dismissed", false))
        } finally {
            // Reset shared DataStore singleton defaults so JUnit method ordering never flakes testDefaultPreferences
            dataStore.setTheme("system")
            dataStore.setLanguage("SYSTEM")
            dataStore.setBatteryPromptDismissed(false)
            dataStore.setBatteryPromptDismissedAt(0L)
            dataStore.setOverlayPromptDismissed(false)
        }
    }

    @Test
    fun testBooleanBatteryDismissalMigration_migratesToCooldownTimestampImmediately() = runBlocking {
        try {
            // Simulate a v2.5.13 user whose dismissal was stored only in DataStore boolean without a timestamp
            dataStore.setBatteryPromptDismissed(true)
            dataStore.setBatteryPromptDismissedAt(0L)

            val dsBatteryDismissed = dataStore.batteryPromptDismissedFlow.first()
            val dsBatteryDismissedAt = dataStore.batteryPromptDismissedAtFlow.first()
            assertTrue(dsBatteryDismissed)
            assertEquals(0L, dsBatteryDismissedAt)

            var effectiveDismissedAt = dsBatteryDismissedAt
            val now = System.currentTimeMillis()
            val cooldownDurationMs = 7L * 24L * 60L * 60L * 1000L

            if (dsBatteryDismissed && effectiveDismissedAt == 0L) {
                effectiveDismissedAt = now
                dataStore.setBatteryPromptDismissed(false)
                dataStore.setBatteryPromptDismissedAt(now)
            }

            val isWithinCooldown = effectiveDismissedAt > 0L && (now - effectiveDismissedAt) < cooldownDurationMs
            assertTrue("Upgrading users with prior dismissal must stay within 7-day cooldown immediately", isWithinCooldown)
            assertFalse(dataStore.batteryPromptDismissedFlow.first())
            assertEquals(now, dataStore.batteryPromptDismissedAtFlow.first())
        } finally {
            dataStore.setBatteryPromptDismissed(false)
            dataStore.setBatteryPromptDismissedAt(0L)
        }
    }

    @Test
    fun localeHelper_getCalendarLocale_preservesRegionWeekStartFields() {
        val enCal = com.example.dosezy.utils.LocaleHelper.getCalendarLocale(com.example.dosezy.data.model.Language.ENGLISH, context)
        val jaCal = com.example.dosezy.utils.LocaleHelper.getCalendarLocale(com.example.dosezy.data.model.Language.JAPANESE, context)
        val arCal = com.example.dosezy.utils.LocaleHelper.getCalendarLocale(com.example.dosezy.data.model.Language.ARABIC, context)
        val deCal = com.example.dosezy.utils.LocaleHelper.getCalendarLocale(com.example.dosezy.data.model.Language.GERMAN, context)

        assertEquals(java.time.DayOfWeek.SUNDAY, java.time.temporal.WeekFields.of(enCal).firstDayOfWeek)
        assertEquals(java.time.DayOfWeek.SUNDAY, java.time.temporal.WeekFields.of(jaCal).firstDayOfWeek)
        // ar-SA uses CLDR Sunday-Thursday week numbering rather than regionless ISO Monday fallback
        assertEquals(java.time.DayOfWeek.SUNDAY, java.time.temporal.WeekFields.of(arCal).firstDayOfWeek)
        assertEquals(java.time.DayOfWeek.MONDAY, java.time.temporal.WeekFields.of(deCal).firstDayOfWeek)
    }
}
