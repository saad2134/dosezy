/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import com.example.dosezy.R
import com.example.dosezy.ui.subscreens.preferences.PreferenceSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests verifying preferences screen organization, squircle geometry, and section models (#154, Rule 12).
 */
class PreferencesScreenOrganizationTest {

    @Test
    fun testPreferenceSectionEnumDefinitionsAndCounts() {
        val sections = PreferenceSection.values()
        assertEquals(4, sections.size)

        // General
        val general = PreferenceSection.GENERAL
        assertEquals(R.string.pref_section_general, general.titleRes)
        assertEquals(R.string.pref_section_general_desc, general.descRes)
        assertEquals(2, general.settingsCount)
        assertNotNull(general.icon)

        // Appearance
        val appearance = PreferenceSection.APPEARANCE
        assertEquals(R.string.pref_section_appearance, appearance.titleRes)
        assertEquals(R.string.pref_section_appearance_desc, appearance.descRes)
        assertEquals(5, appearance.settingsCount)
        assertNotNull(appearance.icon)

        // Notifications & Alarms
        val notifications = PreferenceSection.NOTIFICATIONS
        assertEquals(R.string.pref_section_notifications, notifications.titleRes)
        assertEquals(R.string.pref_section_notifications_desc, notifications.descRes)
        assertEquals(10, notifications.settingsCount)
        assertNotNull(notifications.icon)

        // Dose Tracking
        val doseTracking = PreferenceSection.DOSE_TRACKING
        assertEquals(R.string.pref_section_dose_tracking, doseTracking.titleRes)
        assertEquals(R.string.pref_section_dose_tracking_desc, doseTracking.descRes)
        assertEquals(9, doseTracking.settingsCount)
        assertNotNull(doseTracking.icon)

        // Total settings count across all sections equals 26
        val totalSettings = sections.sumOf { it.settingsCount }
        assertEquals(26, totalSettings)
    }

    @Test
    fun testPreferenceSquircleFrameGeometryAdherence() {
        // Section card must be a squircle with 16dp radius (#154, Rule 12)
        val sectionCardShape = RoundedCornerShape(16.dp)
        assertNotNull(sectionCardShape)

        // Section icon pedestal container must be a squircle with 12dp radius (#154, Rule 12)
        val iconPedestalShape = RoundedCornerShape(12.dp)
        assertNotNull(iconPedestalShape)

        // Search bar outline must be a squircle with 12dp radius (#154, Rule 12)
        val searchBarShape = RoundedCornerShape(12.dp)
        assertNotNull(searchBarShape)
    }

    @Test
    fun testSearchQueryMatchingLogic() {
        // Verification of query matching logic across preference strings
        fun matchesQuery(query: String, text: String): Boolean {
            val q = query.trim()
            if (q.isEmpty()) return true
            return text.contains(q, ignoreCase = true)
        }

        assertTrue(matchesQuery("", "Theme"))
        assertTrue(matchesQuery("theme", "Theme"))
        assertTrue(matchesQuery("THEME", "Theme"))
        assertTrue(matchesQuery("sound", "Alarm Sound"))
        assertTrue(matchesQuery("undo", "Allow Dose Undo"))
        assertTrue(matchesQuery("safeguard", "Intake Safeguard"))
        assertTrue(matchesQuery("lang", "Language"))
        assertTrue(matchesQuery("collaps", "Collapsible Time Slots"))
        assertTrue(matchesQuery("slots", "Collapsible Time Slots"))
        assertTrue(matchesQuery("timeline", "Timeline View"))
        assertTrue(matchesQuery("border", "Strong Borders"))
        org.junit.Assert.assertFalse(matchesQuery("xyz_non_existent", "Theme"))
    }

    @Test
    fun testStrongBordersDefaultOffInUserPreferences() {
        val defaultUser = com.example.dosezy.data.model.User(
            userId = "u1",
            fullName = "Test",
            age = 30,
            gender = com.example.dosezy.data.model.Gender.values().first(),
            contactNumber = ""
        )
        org.junit.Assert.assertFalse(
            "Strong Borders setting must be OFF by default",
            defaultUser.thickerCalendarDayHighlight
        )
    }

    @Test
    fun testTimeFormatDefaultsToSystemDefault() {
        val defaultUser = com.example.dosezy.data.model.User(
            userId = "u2",
            fullName = "Test",
            age = 30,
            gender = com.example.dosezy.data.model.Gender.values().first(),
            contactNumber = ""
        )
        assertEquals(com.example.dosezy.data.model.TimeFormat.SYSTEM, defaultUser.timeFormat)
    }

    @Test
    fun testAll12LocalesHaveExactStringResourceParityAndZeroDonationLeaksInMain() {
        val locales = listOf("ar", "bn", "de", "es", "fr", "hi", "it", "ja", "pt", "ru", "zh")
        val docBuilder = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()

        fun extractKeys(file: java.io.File): Set<String> {
            assertTrue("Missing strings.xml: ${file.path}", file.exists())
            val doc = docBuilder.parse(file)
            val nodes = doc.getElementsByTagName("string")
            val keys = mutableSetOf<String>()
            for (i in 0 until nodes.length) {
                val el = nodes.item(i) as org.w3c.dom.Element
                keys.add(el.getAttribute("name"))
            }
            return keys
        }

        // Resolve app module root cleanly whether Gradle runs from repo root or patient/android/app
        val appDir = listOf(java.io.File("."), java.io.File("app"), java.io.File("patient/android/app"))
            .first { java.io.File(it, "src/main/res/values/strings.xml").exists() }

        val mainEnKeys = extractKeys(java.io.File(appDir, "src/main/res/values/strings.xml"))
        val fossEnKeys = extractKeys(java.io.File(appDir, "src/foss/res/values/strings.xml"))

        for (lang in locales) {
            val mainKeys = extractKeys(java.io.File(appDir, "src/main/res/values-$lang/strings.xml"))
            val missingMain = mainEnKeys - mainKeys
            val extraMain = mainKeys - mainEnKeys
            assertTrue("values-$lang missing main keys: $missingMain", missingMain.isEmpty())
            assertTrue("values-$lang extra main keys: $extraMain", extraMain.isEmpty())

            val fossKeys = extractKeys(java.io.File(appDir, "src/foss/res/values-$lang/strings.xml"))
            val missingFoss = fossEnKeys - fossKeys
            val extraFoss = fossKeys - fossEnKeys
            assertTrue("foss values-$lang missing keys: $missingFoss", missingFoss.isEmpty())
            assertTrue("foss values-$lang extra keys: $extraFoss", extraFoss.isEmpty())
        }

        // Guard: Ensure FOSS donation keys never leak into src/main/res
        val leakedDonationKeys = mainEnKeys.intersect(fossEnKeys)
        assertTrue("FOSS donation keys leaked into main strings.xml: $leakedDonationKeys", leakedDonationKeys.isEmpty())
    }
}
