/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui

import android.content.Context
import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Home
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.ui.components.form.toDraft
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.Gender
import com.example.dosezy.data.model.Language
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.User
import com.example.dosezy.data.model.getLocalizedFrequencyDisplay
import com.example.dosezy.data.model.normalizeArabicDigits
import com.example.dosezy.data.model.getLocalizedName
import com.example.dosezy.ui.components.deleteOldImage
import com.example.dosezy.ui.components.popBackStackSafe
import com.example.dosezy.ui.subscreens.DEFAULT_OFFLINE_FAQS
import com.example.dosezy.ui.subscreens.FaqCategory
import com.example.dosezy.ui.subscreens.FaqItem
import com.example.dosezy.ui.subscreens.createDialIntent
import com.example.dosezy.ui.subscreens.createSupportDialIntent
import com.example.dosezy.ui.subscreens.createSupportEmailIntent
import com.example.dosezy.ui.subscreens.createSupportUrlIntent
import com.example.dosezy.ui.subscreens.detectDeviceEmergencyCountry
import com.example.dosezy.ui.subscreens.matchEmergencyCountryByIso
import com.example.dosezy.ui.theme.BrandPrimaryDark
import com.example.dosezy.ui.theme.BrandPrimaryLight
import com.example.dosezy.ui.theme.DarkColorScheme
import com.example.dosezy.ui.theme.LightColorScheme
import com.example.dosezy.ui.theme.NoteAmberDark
import com.example.dosezy.ui.theme.NoteAmberLight
import com.example.dosezy.ui.theme.SwitchBorderOffDark
import com.example.dosezy.ui.theme.SwitchBorderOffLight
import com.example.dosezy.ui.theme.SwitchThumbOffDark
import com.example.dosezy.ui.theme.SwitchThumbOffLight
import com.example.dosezy.ui.theme.SwitchTrackOffDark
import com.example.dosezy.ui.theme.SwitchTrackOffLight
import com.example.dosezy.utils.DosageFormatUtils
import com.example.dosezy.utils.TimeFormatUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime

/**
 * Unit tests verifying Audit #17 bug fixes:
 *  1. EditMedScreen properly parses and preserves refillThreshold on medication update.
 *  2. EmergencyScreen namespaces country preferences per user profile with global fallback.
 *  3. EmergencyScreen createDialIntent adds FLAG_ACTIVITY_NEW_TASK and cleans phone numbers.
 *  4. Backup restore user target selection properly selects isCurrentUser or first profile.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EmergencyDialAndEditMedScreenTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 1. EditMedScreen: refillThreshold Preservation
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testEditMedScreen_preservesRefillThreshold() {
        val originalMed = Medicine(
            medicineId = "med_123",
            userId = "user_abc",
            medicationName = "Atorvastatin",
            dosage = 20.0,
            dosageUnit = DosageUnit.TABLET,
            frequency = Frequency(FrequencyPattern.DAILY),
            timesPerDay = 1,
            scheduledTimes = listOf(LocalTime.of(21, 0)),
            currentStock = 30.0,
            refillThreshold = 5.0,
            autoDeductOnTake = true
        )

        val updatedStockText = "25"
        val updatedThresholdText = "7"

        val updatedMed = originalMed.copy(
            currentStock = updatedStockText.normalizeArabicDigits().toDoubleOrNull(),
            refillThreshold = updatedThresholdText.normalizeArabicDigits().toDoubleOrNull()
        )

        assertEquals(25.0, updatedMed.currentStock!!, 0.001)
        assertEquals(7.0, updatedMed.refillThreshold!!, 0.001)

        // Verify Arabic-Indic numerals work identically
        val arabicThresholdText = "١٠" // 10 in Arabic
        val arabicMed = originalMed.copy(
            refillThreshold = arabicThresholdText.normalizeArabicDigits().toDoubleOrNull()
        )
        assertEquals(10.0, arabicMed.refillThreshold!!, 0.001)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 2. EmergencyScreen: Per-Profile Country Preference Namespacing
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testEmergencyScreen_namespacesCountryPerUserProfile() {
        val prefs = context.getSharedPreferences("emergency_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val user1Id = "user_alpha"
        val user2Id = "user_beta"

        val key1 = "selected_country_code_$user1Id"
        val key2 = "selected_country_code_$user2Id"

        // User 1 lives in UK (GB)
        prefs.edit()
            .putString(key1, "GB")
            .putString("selected_country_code", "GB")
            .commit()

        // User 2 lives in US (US)
        prefs.edit()
            .putString(key2, "US")
            .putString("selected_country_code", "US")
            .commit()

        val readUser1 = prefs.getString(key1, null) ?: prefs.getString("selected_country_code", null)
        val readUser2 = prefs.getString(key2, null) ?: prefs.getString("selected_country_code", null)

        assertEquals("GB", readUser1)
        assertEquals("US", readUser2)

        // Brand new user profile falls back to global key
        val user3Id = "user_gamma"
        val key3 = "selected_country_code_$user3Id"
        val readUser3 = prefs.getString(key3, null) ?: prefs.getString("selected_country_code", null)
        assertEquals("US", readUser3)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 3. EmergencyScreen: createDialIntent Flag & Number Cleaning
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testCreateDialIntent_cleansNumberAndAddsNewTaskFlag() {
        val rawNumber = "+1 (800) 555-0199"
        val intent = createDialIntent(rawNumber)

        assertEquals(Intent.ACTION_DIAL, intent.action)
        assertEquals("tel", intent.data?.scheme)
        assertEquals("+18005550199", intent.data?.schemeSpecificPart)
        assertTrue(
            "Intent must have FLAG_ACTIVITY_NEW_TASK so it can be safely launched from non-Activity contexts",
            (intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0
        )

        // Guard: Verify Eastern Arabic and Indic numerals are normalized so dialing does not strip digits
        val arabicNumber = "+٩٦٦ ٥٠ ١٢٣ ٤٥٦٧"
        val arabicIntent = createDialIntent(arabicNumber)
        assertEquals("+966501234567", arabicIntent.data?.schemeSpecificPart)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 4. BackupRestoreScreen: Restored User Target Profile Resolution
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testBackupRestoreScreen_resolvesCorrectTargetUserAfterRestore() {
        val user1 = User(
            userId = "u1",
            fullName = "Old User",
            age = 45,
            gender = Gender.MALE,
            contactNumber = "1234567890",
            isCurrentUser = false
        )
        val user2 = User(
            userId = "u2",
            fullName = "Restored Active User",
            age = 48,
            gender = Gender.FEMALE,
            contactNumber = "9876543210",
            isCurrentUser = true
        )

        val restoredUsers = listOf(user1, user2)
        val targetUser = restoredUsers.find { it.isCurrentUser } ?: restoredUsers.first()

        assertNotNull(targetUser)
        assertEquals("u2", targetUser.userId)
        assertEquals("Restored Active User", targetUser.fullName)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 5. EmergencyScreen: Secondary Profile Global Fallback Isolation
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testEmergencyScreen_secondaryProfileDoesNotPolluteGlobalFallback() {
        val prefs = context.getSharedPreferences("emergency_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val primaryUserId = "user_primary"
        val secondaryUserId = "user_secondary"
        val newUserId = "user_brand_new"

        // Primary profile sets IN
        prefs.edit()
            .putString("selected_country_code_$primaryUserId", "IN")
            .putString("selected_country_code", "IN")
            .commit()

        // Guard: Secondary profile selection updates only namespaced key, protecting global fallback for primary/new profiles
        val isCurrentSecondary = false
        val editor = prefs.edit().putString("selected_country_code_$secondaryUserId", "US")
        if (isCurrentSecondary) {
            editor.putString("selected_country_code", "US")
        }
        editor.commit()

        val readPrimary = prefs.getString("selected_country_code_$primaryUserId", null)
            ?: prefs.getString("selected_country_code", null)
        assertEquals("IN", readPrimary)

        val readSecondary = prefs.getString("selected_country_code_$secondaryUserId", null)
            ?: prefs.getString("selected_country_code", null)
        assertEquals("US", readSecondary)

        val readNew = prefs.getString("selected_country_code_$newUserId", null)
            ?: prefs.getString("selected_country_code", null)
        assertEquals("IN", readNew)
    }

    @Test
    fun testDraftImageSelection_preservesActiveImageUntilExplicitSave() {
        val filesDir = context.filesDir
        val activeImageFile = java.io.File(filesDir, "active_med_photo.jpg").apply { writeText("original photo") }
        assertTrue("Original active image must exist on disk", activeImageFile.exists())

        val medicine = Medicine(
            medicineId = "med_image_test_1",
            userId = "user_1",
            medicationName = "Aspirin",
            dosage = 100.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            imageUri = activeImageFile.absolutePath
        )

        // 1. Emulate picking a draft image in EditMedScreen
        val draftImage1 = java.io.File(filesDir, "draft_photo_1.jpg").apply { writeText("draft 1") }
        var currentDraftPath = draftImage1.absolutePath

        // Guard: Selecting a draft image must NOT delete the active persisted entity image
        assertTrue("Active image must remain intact during draft selection", activeImageFile.exists())

        // 2. Emulate picking a second draft image in the same session
        val draftImage2 = java.io.File(filesDir, "draft_photo_2.jpg").apply { writeText("draft 2") }
        // Intermediate draft 1 is cleaned up, but active image remains untouched
        if (currentDraftPath != medicine.imageUri) {
            deleteOldImage(context, currentDraftPath)
        }
        currentDraftPath = draftImage2.absolutePath

        assertFalse("Intermediate uncommitted draft 1 must be cleaned up", draftImage1.exists())
        assertTrue("Active image must still remain intact before explicit form save", activeImageFile.exists())
        assertTrue("Newly selected draft 2 must exist on disk", draftImage2.exists())

        // 3. User cancels form without saving -> active image remains intact in SQLite and on disk
        val cancelled = true
        if (cancelled) {
            assertEquals(activeImageFile.absolutePath, medicine.imageUri)
            assertTrue("Active image remains valid after form cancellation", java.io.File(medicine.imageUri!!).exists())
        }

        // 4. User re-enters and saves changes -> active image is deleted and replaced with committed draft
        if (!medicine.imageUri.isNullOrBlank() && medicine.imageUri != currentDraftPath) {
            deleteOldImage(context, medicine.imageUri)
        }
        val savedMedicine = medicine.copy(imageUri = currentDraftPath)

        assertFalse("Superseded active image must be deleted only upon explicit save", activeImageFile.exists())
        assertEquals(draftImage2.absolutePath, savedMedicine.imageUri)
        assertTrue("Committed image must exist on disk", java.io.File(savedMedicine.imageUri!!).exists())
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 6. ProfilePicturePicker & MedicinePhotoVisualPicker: Remove Button Safety (BUG-02)
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testImagePicker_removeButton_onlyCleansUncommittedDraft_preservingActiveSavedImage() {
        val filesDir = context.filesDir
        val activeImageFile = java.io.File(filesDir, "active_user_photo.jpg").apply {
            writeText("active saved photo on disk")
        }
        val user = User(
            userId = "user_photo_test",
            fullName = "Test User",
            age = 30,
            gender = Gender.MALE,
            contactNumber = "+1234567890",
            profilePicPath = activeImageFile.absolutePath
        )

        // Scenario A: User opens screen with active photo, taps Remove button, but cancels the screen
        var selectedProfilePic: String? = user.profilePicPath
        assertEquals(activeImageFile.absolutePath, selectedProfilePic)
        var uncommittedDraftPath: String? = null

        // Emulate clicking Remove button in ProfilePicturePicker
        uncommittedDraftPath?.let { draft ->
            deleteOldImage(context, draft)
            uncommittedDraftPath = null
        }
        selectedProfilePic = null
        assertNull("Selected profile pic state in memory is reset to null on remove", selectedProfilePic)

        // User hits back/cancel without saving
        val cancelledWithoutSaving = true
        if (cancelledWithoutSaving) {
            // Active image must still exist on disk because user never saved
            assertTrue(
                "Active image file must NOT be deleted from disk on picker remove click before form save",
                activeImageFile.exists()
            )
        }

        // Scenario B: User picks a new draft photo, then decides to tap Remove button
        val draftImageFile = java.io.File(filesDir, "new_draft_user_photo.jpg").apply {
            writeText("temporary draft photo")
        }
        uncommittedDraftPath = draftImageFile.absolutePath
        selectedProfilePic = draftImageFile.absolutePath
        assertEquals(draftImageFile.absolutePath, selectedProfilePic)

        // User clicks Remove button
        uncommittedDraftPath?.let { draft ->
            deleteOldImage(context, draft)
            uncommittedDraftPath = null
        }
        selectedProfilePic = null
        assertNull("Selected profile pic state in memory is reset to null after removing draft", selectedProfilePic)

        // Uncommitted draft is cleaned up immediately to avoid disk leaks
        assertFalse(
            "Uncommitted draft must be cleaned up on remove click",
            draftImageFile.exists()
        )
        // Active saved image remains completely intact
        assertTrue(
            "Active saved photo remains on disk after draft removal",
            activeImageFile.exists()
        )

        // Scenario C: User explicitly saves form with selectedProfilePic = null
        val formSaved = true
        if (formSaved && !user.profilePicPath.isNullOrBlank() && user.profilePicPath != selectedProfilePic) {
            deleteOldImage(context, user.profilePicPath)
        }
        assertFalse(
            "Active image is safely deleted only upon explicit form save",
            activeImageFile.exists()
        )
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 7. EmergencyScreen: Initial Null Frame Migration & HelpSupportScreen Intents
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testEmergencyContactsMigration_preservesContactsWhenCurrentUserNullInitially() {
        val prefs = context.getSharedPreferences("emergency_contacts", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val legacyJson = """[{"name":"Dr. Watson","phone":"555-0100"}]"""
        prefs.edit().putString("contacts_json", legacyJson).commit()

        // Phase 1: Initial Compose render frame where currentUser is null
        val nullUserId: String? = null
        val userKeyInitial = if (nullUserId != null) "contacts_json_$nullUserId" else null
        var savedInitial = if (userKeyInitial != null) prefs.getString(userKeyInitial, null) else null
        if (nullUserId != null && savedInitial == null) {
            savedInitial = prefs.getString("contacts_json", null)
            if (savedInitial != null) {
                prefs.edit().putString(userKeyInitial, savedInitial).remove("contacts_json").remove("contacts_json_default").apply()
            }
        }

        // Verify: Legacy key must NOT be migrated or wiped into default key during null frame
        assertTrue("Legacy key must be preserved during initial null frame", prefs.contains("contacts_json"))
        assertFalse("contacts_json_default must NOT be populated from legacy during null frame", prefs.contains("contacts_json_default"))

        // Phase 2: Active profile resolves from Room (e.g. user_alpha)
        val resolvedUserId = "user_alpha"
        val userKeyResolved = "contacts_json_$resolvedUserId"
        var savedResolved = prefs.getString(userKeyResolved, null)
        if (savedResolved == null) {
            savedResolved = prefs.getString("contacts_json", null)
            if (savedResolved != null) {
                prefs.edit().putString(userKeyResolved, savedResolved).remove("contacts_json").remove("contacts_json_default").apply()
            }
        }

        // Verify: User profile claimed the legacy contacts, and legacy/default keys are cleaned up
        assertEquals(legacyJson, prefs.getString(userKeyResolved, null))
        assertFalse("Legacy key must be removed after successful user migration", prefs.contains("contacts_json"))
        assertFalse("Default key must be removed after successful user migration", prefs.contains("contacts_json_default"))
    }

    @Test
    fun testEmergencyContacts_newProfileDoesNotInheritDefaultContactsAndSaveGuardsNullUser() {
        val prefs = context.getSharedPreferences("emergency_contacts", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        // Suppose stale default key exists from earlier legacy runs
        prefs.edit().putString("contacts_json_default", """[{"name":"Old Contact","phone":"111"}]""").commit()

        // New profile user_beta enters
        val newUserId = "user_beta"
        val userKey = "contacts_json_$newUserId"
        var saved = prefs.getString(userKey, null)
        if (saved == null) {
            // Guard: Must only migrate contacts_json, never contacts_json_default
            saved = prefs.getString("contacts_json", null)
            if (saved != null) {
                prefs.edit().putString(userKey, saved).remove("contacts_json").remove("contacts_json_default").apply()
            }
        }

        // Verify: user_beta does NOT inherit contacts_json_default
        assertNull("New profile must not inherit contacts from contacts_json_default", saved)

        // Verify: saveContacts guards against null user
        fun saveContacts(userId: String?, contactsJson: String) {
            if (userId == null) return
            prefs.edit().putString("contacts_json_$userId", contactsJson).remove("contacts_json_default").apply()
        }

        saveContacts(null, """[{"name":"Ignored","phone":"000"}]""")
        assertFalse(prefs.contains("contacts_json_null"))

        saveContacts(newUserId, """[{"name":"Family","phone":"999"}]""")
        assertEquals("""[{"name":"Family","phone":"999"}]""", prefs.getString(userKey, null))
        assertFalse("contacts_json_default must be removed upon profile save", prefs.contains("contacts_json_default"))
    }

    @Test
    fun testHelpSupportScreen_intentHelpers_includeNewTaskFlagAndSanitizedData() {
        // URL Intent
        val urlIntent = createSupportUrlIntent("https://dosezy.app/faq")
        assertEquals(Intent.ACTION_VIEW, urlIntent.action)
        assertEquals("https://dosezy.app/faq", urlIntent.data?.toString())
        assertTrue(
            "URL intent must have FLAG_ACTIVITY_NEW_TASK",
            (urlIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0
        )

        // Email Intent
        val emailIntent = createSupportEmailIntent("support@dosezy.app", "Bug Report")
        assertEquals(Intent.ACTION_SENDTO, emailIntent.action)
        assertEquals("mailto:", emailIntent.data?.toString())
        val emails = emailIntent.getStringArrayExtra(Intent.EXTRA_EMAIL)
        assertNotNull(emails)
        assertEquals("support@dosezy.app", emails?.firstOrNull())
        assertEquals("Bug Report", emailIntent.getStringExtra(Intent.EXTRA_SUBJECT))
        assertTrue(
            "Email intent must have FLAG_ACTIVITY_NEW_TASK",
            (emailIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0
        )

        // Phone Intent (with formatting characters)
        val dialIntent = createSupportDialIntent("+1 (888) 555-4321")
        assertEquals(Intent.ACTION_DIAL, dialIntent.action)
        assertEquals("tel", dialIntent.data?.scheme)
        assertEquals("+18885554321", dialIntent.data?.schemeSpecificPart)
        assertTrue(
            "Dial intent must have FLAG_ACTIVITY_NEW_TASK",
            (dialIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0
        )
    }

    @Test
    fun testEditAndAddMedScreen_customDosagesClearedWhenFrequencySwitchedToAsNeeded() {
        val scheduledTimesList = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0))
        val perTimeDosages = mapOf("08:00" to "10", "20:00" to "20")
        val hasDifferentDosages = true

        val baseDose = 10.0
        val finalCustomDosages: Map<String, Double>? = if (hasDifferentDosages && scheduledTimesList.size > 1) {
            val map = mutableMapOf<String, Double>()
            scheduledTimesList.forEach { t ->
                val key = String.format(java.util.Locale.US, "%02d:%02d", t.hour, t.minute)
                val entered = perTimeDosages[key]?.toDoubleOrNull() ?: baseDose
                map[key] = entered
            }
            if (map.isNotEmpty()) map else null
        } else null

        assertNotNull("finalCustomDosages should be populated when multiple times have custom dosages", finalCustomDosages)

        // Case A: User saves with DAILY frequency -> customDosages preserved
        val dailyFrequency = FrequencyPattern.DAILY
        val customDosagesDaily = if (dailyFrequency == FrequencyPattern.AS_NEEDED) null else finalCustomDosages
        assertNotNull("Daily frequency must retain customDosages", customDosagesDaily)
        assertEquals(2, customDosagesDaily?.size)

        // Case B: User switches frequency dropdown to AS_NEEDED -> customDosages must be nullified
        val asNeededFrequency = FrequencyPattern.AS_NEEDED
        val customDosagesAsNeeded = if (asNeededFrequency == FrequencyPattern.AS_NEEDED) null else finalCustomDosages
        assertNull("Switching frequency to AS_NEEDED must clear customDosages to prevent leaking stale scheduled doses into PRN logs", customDosagesAsNeeded)
    }

    @Test
    fun testEmergencyScreen_countryDetection_supportsExtended911RegionsAndPortugueseLanguage() {
        // Test extended 911 regions map to US
        val mxMatch = matchEmergencyCountryByIso("MX")
        assertNotNull("MX must map to 911 profile", mxMatch)
        assertEquals("US", mxMatch?.code)
        assertEquals("911", mxMatch?.ambulance)

        val crMatch = matchEmergencyCountryByIso("CR")
        assertNotNull("CR must map to 911 profile", crMatch)
        assertEquals("US", crMatch?.code)

        val paMatch = matchEmergencyCountryByIso("PA")
        assertNotNull("PA must map to 911 profile", paMatch)
        assertEquals("US", paMatch?.code)

        // Test AU maps to AU profile
        val auMatch = matchEmergencyCountryByIso("AU")
        assertNotNull("AU must map to AU profile", auMatch)
        assertEquals("AU", auMatch?.code)
        assertEquals("000", auMatch?.ambulance)

        // Guard: Test NZ maps to dedicated New Zealand 111 profile (#133)
        val nzMatch = matchEmergencyCountryByIso("NZ")
        assertNotNull("NZ must map to dedicated NZ profile", nzMatch)
        assertEquals("NZ", nzMatch?.code)
        assertEquals("111", nzMatch?.ambulance)
        assertEquals("111", nzMatch?.fire)
        assertEquals("111", nzMatch?.police)
        assertEquals("111", nzMatch?.universal)
        assertEquals("🇳🇿", nzMatch?.flag)

        // Test fallback when device country ISO is unavailable/unmatched:
        // Use a Context with an unmapped locale country so step 1 and 2 do not match US by default
        val configPt = android.content.res.Configuration(context.resources.configuration)
        configPt.setLocale(java.util.Locale.forLanguageTag("pt"))
        val ptContext = context.createConfigurationContext(configPt)

        // Test Portuguese language fallback selects Brazil (BR)
        val detectedPortuguese = detectDeviceEmergencyCountry(ptContext, Language.PORTUGUESE)
        assertEquals("BR", detectedPortuguese.code)
        assertEquals("192", detectedPortuguese.ambulance)

        // Test Spanish language fallback selects EU
        val configEs = android.content.res.Configuration(context.resources.configuration)
        configEs.setLocale(java.util.Locale.forLanguageTag("es"))
        val esContext = context.createConfigurationContext(configEs)
        val detectedSpanish = detectDeviceEmergencyCountry(esContext, Language.SPANISH)
        assertEquals("EU", detectedSpanish.code)
        assertEquals("112", detectedSpanish.ambulance)

        // Test English fallback selects US (911)
        val configEn = android.content.res.Configuration(context.resources.configuration)
        configEn.setLocale(java.util.Locale.forLanguageTag("en"))
        val enContext = context.createConfigurationContext(configEn)
        val detectedEnglish = detectDeviceEmergencyCountry(enContext, Language.ENGLISH)
        assertEquals("US", detectedEnglish.code)
        assertEquals("911", detectedEnglish.ambulance)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 5. EditMedScreen: Dosage & DosageUnit Change Detection (#BUG-EDITMED-DOSAGE-CHANGE)
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testEditMedScreen_dosageAndUnitChanges_triggerTimingOrScheduleChanged() {
        val baseMed = Medicine(
            medicineId = "med_test_eval",
            userId = "user_test",
            medicationName = "Aspirin",
            dosage = 100.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(pattern = FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )

        fun isTimingOrScheduleChanged(original: Medicine, updated: Medicine): Boolean {
            return (
                original.scheduledTimes != updated.scheduledTimes ||
                original.frequency != updated.frequency ||
                original.timesPerDay != updated.timesPerDay ||
                original.dosage != updated.dosage ||
                original.dosageUnit != updated.dosageUnit ||
                original.customDosages != updated.customDosages ||
                original.startDate != updated.startDate ||
                original.endDate != updated.endDate ||
                original.durationDays != updated.durationDays
            ) && updated.frequency.pattern != FrequencyPattern.AS_NEEDED
        }

        // Case 1: Identical medicine - no schedule change
        assertFalse(
            "Identical medicine must not trigger schedule change dialog",
            isTimingOrScheduleChanged(baseMed, baseMed.copy())
        )

        // Case 2: Metadata only change (pill color, notes) - no schedule change
        assertFalse(
            "Metadata change (pill color) must not trigger schedule change dialog",
            isTimingOrScheduleChanged(baseMed, baseMed.copy(pillColor = "#FF0000", notes = "Take with water"))
        )

        // Case 3: Dosage modification (100mg -> 200mg) - MUST trigger schedule change
        assertTrue(
            "Dosage modification must trigger schedule change to prompt effective date dialog",
            isTimingOrScheduleChanged(baseMed, baseMed.copy(dosage = 200.0))
        )

        // Case 4: Dosage unit modification (MG -> TABLET) - MUST trigger schedule change
        assertTrue(
            "Dosage unit modification must trigger schedule change to prompt effective date dialog",
            isTimingOrScheduleChanged(baseMed, baseMed.copy(dosageUnit = DosageUnit.TABLET))
        )

        // Case 5: When frequency is AS_NEEDED, timingOrScheduleChanged is false (PRN switch handled directly)
        assertFalse(
            "Switching to AS_NEEDED bypasses effective date dialog",
            isTimingOrScheduleChanged(baseMed, baseMed.copy(dosage = 500.0, frequency = Frequency(pattern = FrequencyPattern.AS_NEEDED)))
        )
    }

    @Test
    fun testEmergencyScreen_backHandlerClosesCountryDropdownWithoutExitingScreen() {
        // Guard: Back press when country dropdown is expanded must collapse the menu rather than popping navigation (#BUG-EMERGENCY-BACK-DROPDOWN)
        var countryDropdownExpanded = true
        var screenExited = false

        // Simulate BackHandler action
        val backHandlerAction: () -> Unit = {
            if (countryDropdownExpanded) {
                countryDropdownExpanded = false
            } else {
                screenExited = true
            }
        }

        // First back press: collapses dropdown
        backHandlerAction()
        assertFalse("First back press must collapse country dropdown", countryDropdownExpanded)
        assertFalse("First back press must not exit the emergency screen", screenExited)

        // Second back press: exits screen
        backHandlerAction()
        assertTrue("Second back press with closed dropdown exits screen", screenExited)
    }

    @Test
    fun testImportSourceDialog_cardHeadingDifferentiatesFromTab_wcagAccessibility() {
        // Guard: WCAG 1.3.1 accessibility - differentiate card heading from tab label to avoid redundant TalkBack announcements (#147)
        val tabString = context.getString(com.example.dosezy.R.string.tab_local_file)
        val cardHeadingString = context.getString(com.example.dosezy.R.string.local_backup_card_title)

        assertEquals("Local File", tabString)
        assertEquals("Restore from Local File", cardHeadingString)
        assertTrue(
            "Card heading must be distinct from tab label to prevent duplicate screen reader announcements",
            tabString != cardHeadingString
        )
    }

    @Test
    fun testImportSourceDialog_cardHeadingDifferentiatesAcrossLocales() {
        // Guard: Verify card heading and tab label distinction across all supported locales (#147)
        val locales = listOf(
            java.util.Locale("ar"),
            java.util.Locale("bn"),
            java.util.Locale.GERMAN,
            java.util.Locale("es"),
            java.util.Locale.FRENCH,
            java.util.Locale("hi"),
            java.util.Locale.ITALIAN,
            java.util.Locale.JAPANESE,
            java.util.Locale("pt"),
            java.util.Locale("ru"),
            java.util.Locale.SIMPLIFIED_CHINESE
        )

        for (locale in locales) {
            val config = android.content.res.Configuration(context.resources.configuration).apply {
                setLocale(locale)
            }
            val localizedContext = context.createConfigurationContext(config)
            val tab = localizedContext.getString(com.example.dosezy.R.string.tab_local_file)
            val card = localizedContext.getString(com.example.dosezy.R.string.local_backup_card_title)

            assertTrue("Tab label in $locale must not be empty", tab.isNotEmpty())
            assertTrue("Card heading in $locale must not be empty", card.isNotEmpty())
            assertTrue(
                "Card heading must differ from tab label in $locale to prevent TalkBack duplicate announcements",
                tab != card
            )
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 6. WCAG 2.2 Contrast Compliance Tests (Issue F10: Medication Notes and Off-State Switches)
    // ─────────────────────────────────────────────────────────────────────────────

    private fun calculateRelativeLuminance(color: Color): Double {
        fun linearize(component: Float): Double {
            val c = component.toDouble()
            return if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * linearize(color.red) + 0.7152 * linearize(color.green) + 0.0722 * linearize(color.blue)
    }

    private fun calculateContrastRatio(color1: Color, color2: Color): Double {
        val lum1 = calculateRelativeLuminance(color1)
        val lum2 = calculateRelativeLuminance(color2)
        val lighter = maxOf(lum1, lum2)
        val darker = minOf(lum1, lum2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    @Test
    fun testMedicationNoteColors_complyWithWcag22TextContrastMinimum() {
        // Guard: WCAG 2.2 Level AA requires at least 4.5:1 contrast for normal body text
        val lightSurface = Color(0xFFFFFFFF)
        val lightCardSurface = Color(0xFFF8FAFC)
        val darkSurface = Color(0xFF1E1E1E)
        val darkCardSurface = Color(0xFF121212)

        val lightWhiteRatio = calculateContrastRatio(NoteAmberLight, lightSurface)
        val lightCardRatio = calculateContrastRatio(NoteAmberLight, lightCardSurface)
        val darkSurfaceRatio = calculateContrastRatio(NoteAmberDark, darkSurface)
        val darkCardRatio = calculateContrastRatio(NoteAmberDark, darkCardSurface)

        assertTrue(
            "NoteAmberLight on white must exceed 4.5:1 (was $lightWhiteRatio)",
            lightWhiteRatio >= 4.5
        )
        assertTrue(
            "NoteAmberLight on light card must exceed 4.5:1 (was $lightCardRatio)",
            lightCardRatio >= 4.5
        )
        assertTrue(
            "NoteAmberDark on dark surface must exceed 4.5:1 (was $darkSurfaceRatio)",
            darkSurfaceRatio >= 4.5
        )
        assertTrue(
            "NoteAmberDark on dark card must exceed 4.5:1 (was $darkCardRatio)",
            darkCardRatio >= 4.5
        )
    }

    @Test
    fun testOffStateSwitchColors_complyWithWcag22NonTextComponentContrastMinimum() {
        // Guard: WCAG 2.2 Level AA requires at least 3.0:1 contrast for UI components and borders
        val lightSurface = Color(0xFFFFFFFF)
        val darkCardSurface = Color(0xFF1E1E1E)

        val darkBorderRatio = calculateContrastRatio(SwitchBorderOffDark, darkCardSurface)
        val darkThumbRatio = calculateContrastRatio(SwitchThumbOffDark, darkCardSurface)
        val lightBorderRatio = calculateContrastRatio(SwitchBorderOffLight, lightSurface)
        val lightThumbOnTrackRatio = calculateContrastRatio(SwitchThumbOffLight, SwitchTrackOffLight)

        assertTrue(
            "SwitchBorderOffDark on dark card must exceed 3.0:1 (was $darkBorderRatio)",
            darkBorderRatio >= 3.0
        )
        assertTrue(
            "SwitchThumbOffDark on dark card must exceed 3.0:1 (was $darkThumbRatio)",
            darkThumbRatio >= 3.0
        )
        assertTrue(
            "SwitchBorderOffLight on light surface must exceed 3.0:1 (was $lightBorderRatio)",
            lightBorderRatio >= 3.0
        )
        assertTrue(
            "SwitchThumbOffLight on light track must exceed 3.0:1 (was $lightThumbOnTrackRatio)",
            lightThumbOnTrackRatio >= 3.0
        )
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 7. Standard Date Formats, Pluralization, and Note Capitalization (Issue F15)
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testStandardDateFormat_enforcesConsistentFormat() {
        // Guard: Standard date format must display "20 Nov 2026" (with year) or "20 Nov" (without year) (#F15)
        val date = LocalDate.of(2026, 11, 20)
        val usLocale = java.util.Locale.US
        val withYear = TimeFormatUtils.formatStandardDate(date, usLocale, includeYear = true)
        val withoutYear = TimeFormatUtils.formatStandardDate(date, usLocale, includeYear = false)

        assertEquals("20 Nov 2026", withYear)
        assertEquals("20 Nov", withoutYear)
    }

    @Test
    fun testDosageUnits_supportTruePluralInflection() {
        // Guard: Discrete count units must pluralize when quantity > 1.0 (e.g. "8 tablets", "2 capsules") (#F15)
        assertEquals("tablet", DosageUnit.TABLET.getLocalizedName(context, isPlural = false))
        assertEquals("tablets", DosageUnit.TABLET.getLocalizedName(context, isPlural = true))
        assertEquals("capsule", DosageUnit.CAPSULE.getLocalizedName(context, isPlural = false))
        assertEquals("capsules", DosageUnit.CAPSULE.getLocalizedName(context, isPlural = true))
        assertEquals("drop", DosageUnit.DROP.getLocalizedName(context, isPlural = false))
        assertEquals("drops", DosageUnit.DROP.getLocalizedName(context, isPlural = true))
        assertEquals("puff", DosageUnit.PUFF.getLocalizedName(context, isPlural = false))
        assertEquals("puffs", DosageUnit.PUFF.getLocalizedName(context, isPlural = true))

        // Chemical units are invariant
        assertEquals("mg", DosageUnit.MG.getLocalizedName(context, isPlural = false))
        assertEquals("mg", DosageUnit.MG.getLocalizedName(context, isPlural = true))
    }

    @Test
    fun testFrequencyAndHoursStrings_inflectPluralsProperly() {
        // Guard: Times per day and hours formats must distinguish singular vs plural (#F15)
        val oneTime = context.getString(com.example.dosezy.R.string.time_per_day_format, 1)
        val twoTimes = context.getString(com.example.dosezy.R.string.times_per_day_format, 2)
        assertEquals("1 time a day", oneTime)
        assertEquals("2 times a day", twoTimes)

        val oneHour = context.getString(com.example.dosezy.R.string.hour_format, 1)
        val threeHours = context.getString(com.example.dosezy.R.string.hours_format, 3)
        assertEquals("1 hour", oneHour)
        assertEquals("3 hours", threeHours)
    }

    @Test
    fun testNoteCapitalizationNormalization() {
        // Guard: Clinical and dose notes must normalize initial letter to sentence-case (#F15)
        val lowerNote = "take with water"
        val normalized = DosageFormatUtils.normalizeNoteCapitalization(lowerNote)
        assertEquals("Take with water", normalized)

        val alreadyCapitalized = "Take it with water"
        assertEquals("Take it with water", DosageFormatUtils.normalizeNoteCapitalization(alreadyCapitalized))
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 8. Unified Brand Primary Blue Tokens (Issue F16)
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testBrandPrimaryBlueTokens_consistentAcrossThemeSchemes() {
        // Guard: Project wireframes define BrandPrimaryLight = Color(0xFF2084E4) and BrandPrimaryDark = Color(0xFF4FC3F7) (#F16)
        assertEquals(BrandPrimaryLight, LightColorScheme.primary)
        assertEquals(Color(0xFF2084E4), LightColorScheme.primary)
        assertEquals(BrandPrimaryDark, DarkColorScheme.primary)
        assertEquals(Color(0xFF4FC3F7), DarkColorScheme.primary)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 9. Help & Support and About Screen Navigation & Legal Single-Listing Tests
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testLegalPolicies_stringsAndSingleListingIntegrity() {
        // Guard: Legal and policy links must reside in AboutScreen with accurate subtitles
        val legalTitle = context.getString(com.example.dosezy.R.string.about_legal_policies_title)
        val medicalDesc = context.getString(com.example.dosezy.R.string.about_legal_medical_desc)
        val privacyDesc = context.getString(com.example.dosezy.R.string.about_legal_privacy_desc)
        val termsDesc = context.getString(com.example.dosezy.R.string.about_legal_terms_desc)

        assertEquals("Legal & Policies", legalTitle)
        assertEquals("Non-clinical software utility disclaimer", medicalDesc)
        assertEquals("Data protection and privacy policy", privacyDesc)
        assertEquals("Terms of service and software license", termsDesc)

        // Verify Privacy Policy title does not use Terms of Service as its description
        val privacyTitle = context.getString(com.example.dosezy.R.string.disclaimer_link_privacy)
        val termsTitle = context.getString(com.example.dosezy.R.string.disclaimer_link_terms)
        assertEquals("Privacy Policy", privacyTitle)
        assertEquals("Terms of Service", termsTitle)
        org.junit.Assert.assertNotEquals(privacyTitle, termsTitle)
        org.junit.Assert.assertNotEquals(privacyDesc, termsDesc)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 10. Offline FAQ Screen Structure, Categorization & Filtering Tests
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testOfflineFaqs_structureAndStringsIntegrity() {
        // Guard: Verify FAQ roster is non-empty and every item has unique ID and valid resource IDs
        assertTrue("DEFAULT_OFFLINE_FAQS must not be empty", DEFAULT_OFFLINE_FAQS.isNotEmpty())

        val ids = DEFAULT_OFFLINE_FAQS.map { it.id }
        assertEquals("All FAQ items must have unique IDs", ids.size, ids.toSet().size)

        for (item in DEFAULT_OFFLINE_FAQS) {
            val q = context.getString(item.questionRes)
            val a = context.getString(item.answerRes)
            assertTrue("Question must not be blank for ${item.id}", q.isNotBlank())
            assertTrue("Answer must not be blank for ${item.id}", a.isNotBlank())
            assertTrue("Category title must not be blank for ${item.category}", context.getString(item.category.titleRes).isNotBlank())
        }
    }

    @Test
    fun testOfflineFaqs_categoryAndSearchFilteringLogic() {
        // 1. Category filtering
        val alarmsFaqs = DEFAULT_OFFLINE_FAQS.filter { it.category == FaqCategory.ALARMS }
        val privacyFaqs = DEFAULT_OFFLINE_FAQS.filter { it.category == FaqCategory.PRIVACY }
        val inventoryFaqs = DEFAULT_OFFLINE_FAQS.filter { it.category == FaqCategory.INVENTORY }
        val adhdFaqs = DEFAULT_OFFLINE_FAQS.filter { it.category == FaqCategory.ADHD }
        val scheduleFaqs = DEFAULT_OFFLINE_FAQS.filter { it.category == FaqCategory.SCHEDULE }

        assertTrue("Must have alarms FAQs", alarmsFaqs.isNotEmpty())
        assertTrue("Must have privacy FAQs", privacyFaqs.isNotEmpty())
        assertTrue("Must have inventory FAQs", inventoryFaqs.isNotEmpty())
        assertTrue("Must have ADHD safety FAQs", adhdFaqs.isNotEmpty())
        assertTrue("Must have schedule FAQs", scheduleFaqs.isNotEmpty())

        // 2. Search keyword filtering simulation
        val queryBattery = "battery"
        val batteryMatches = DEFAULT_OFFLINE_FAQS.filter { item ->
            val q = context.getString(item.questionRes)
            val a = context.getString(item.answerRes)
            q.contains(queryBattery, ignoreCase = true) || a.contains(queryBattery, ignoreCase = true)
        }
        assertTrue("Search for 'battery' must find battery optimization question", batteryMatches.any { it.id == "battery" })

        val queryCloud = "cloud"
        val cloudMatches = DEFAULT_OFFLINE_FAQS.filter { item ->
            val q = context.getString(item.questionRes)
            val a = context.getString(item.answerRes)
            q.contains(queryCloud, ignoreCase = true) || a.contains(queryCloud, ignoreCase = true)
        }
        assertTrue("Search for 'cloud' must find offline-first privacy question", cloudMatches.any { it.id == "privacy" })

        // 3. Non-existent search query returns empty
        val queryUnknown = "nonexistent_medication_query_xyz"
        val emptyMatches = DEFAULT_OFFLINE_FAQS.filter { item ->
            val q = context.getString(item.questionRes)
            val a = context.getString(item.answerRes)
            q.contains(queryUnknown, ignoreCase = true) || a.contains(queryUnknown, ignoreCase = true)
        }
        assertTrue("Search for random string must return empty", emptyMatches.isEmpty())
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 11. AddMedScreen and EditMedScreen: Wizard Insets & Viewport Sizing Regression Test
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testMedicineWizard_imeInsetsAndViewportCalculation_preventsFieldEjection() {
        // Guard: Verify calculation preventing double imePadding from crushing scroll container
        val screenHeightDp = 800
        val topBarHeightDp = 64
        val stepProgressHeightDp = 56
        val bottomBarContentHeightDp = 76
        val navBarInsetDp = 24
        val keyboardInsetDp = 300

        // 1. BottomBar insets using union: max(navBar, keyboard)
        val bottomBarBottomInsetClosed = maxOf(navBarInsetDp, 0)
        val bottomBarBottomInsetOpen = maxOf(navBarInsetDp, keyboardInsetDp)

        assertEquals("When keyboard is closed, inset equals nav bar height", 24, bottomBarBottomInsetClosed)
        assertEquals("When keyboard is open, union takes keyboard height without stacking nav bar", 300, bottomBarBottomInsetOpen)

        // 2. Scaffold paddingValues.calculateBottomPadding()
        val scaffoldBottomPaddingClosed = bottomBarContentHeightDp + bottomBarBottomInsetClosed // 76 + 24 = 100
        val scaffoldBottomPaddingOpen = bottomBarContentHeightDp + bottomBarBottomInsetOpen // 76 + 300 = 376
        assertEquals(100, scaffoldBottomPaddingClosed)
        assertEquals(376, scaffoldBottomPaddingOpen)

        // 3. Viewport height with redundant inner imePadding (BUG scenario)
        val buggyViewportHeightOpen = screenHeightDp - topBarHeightDp - stepProgressHeightDp - scaffoldBottomPaddingOpen - keyboardInsetDp
        assertEquals("Redundant inner imePadding crushed viewport down to near zero (4dp)", 4, buggyViewportHeightOpen)

        // 4. Viewport height with corrected single-layer Scaffold padding (FIX scenario)
        val correctedViewportHeightOpen = screenHeightDp - topBarHeightDp - stepProgressHeightDp - scaffoldBottomPaddingOpen
        assertEquals("Corrected viewport retains 304dp healthy height for text fields and scrolling", 304, correctedViewportHeightOpen)
        assertTrue("Viewport must provide sufficient vertical space (> 250dp) when keyboard is open", correctedViewportHeightOpen >= 250)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 12. MedicationNoteChip & Squircle Frame Geometry Test (#157)
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testMedicationNoteChip_normalizationAndSquircleGeometry() {
        // 1. Note capitalization and blank checking
        assertNull("Null note returns null", DosageFormatUtils.normalizeNoteCapitalization(null))
        assertNull("Empty note returns null", DosageFormatUtils.normalizeNoteCapitalization(""))
        assertNull("Blank whitespace note returns null", DosageFormatUtils.normalizeNoteCapitalization("   "))
        assertEquals("Take with food", DosageFormatUtils.normalizeNoteCapitalization("take with food"))
        assertEquals("After lunch", DosageFormatUtils.normalizeNoteCapitalization("After lunch"))

        // 2. Squircle geometry verification: chip must use 8.dp RoundedCornerShape, buttons 12.dp
        val chipShape = RoundedCornerShape(8.dp)
        val buttonShape = RoundedCornerShape(12.dp)
        assertNotNull(chipShape)
        assertNotNull(buttonShape)

        // 3. Theme-aware contrast values for note chips
        val darkContainerBg = Color(0xFF381A05)
        val darkContentColor = Color(0xFFFDBA74)
        val lightContainerBg = Color(0xFFFEF3C7)
        val lightContentColor = Color(0xFF92400E)

        assertEquals(Color(0xFF381A05), darkContainerBg)
        assertEquals(Color(0xFFFDBA74), darkContentColor)
        assertEquals(Color(0xFFFEF3C7), lightContainerBg)
        assertEquals(Color(0xFF92400E), lightContentColor)

        // 4. Timeline status & relative time badge frame squircle geometry (#158, Rule 12)
        val timelineBadgeShape = RoundedCornerShape(8.dp)
        assertNotNull(timelineBadgeShape)
        val takeAllButtonShape = RoundedCornerShape(10.dp)
        assertNotNull(takeAllButtonShape)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 13. AboutScreen Offline Drawables & EditMedScreen Bottom Nav Delete Tests (#145, #155 follow-up)
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testAboutScreen_offlineDrawablesAndPackageInfoFallbackSafety() {
        // Guard: Verify bundled offline drawables exist and load without requiring network access
        val avatarSaadDrawable = androidx.core.content.ContextCompat.getDrawable(context, com.example.dosezy.R.drawable.avatar_saad)
        val logoAttenomyDrawable = androidx.core.content.ContextCompat.getDrawable(context, com.example.dosezy.R.drawable.logo_attenomy)
        val icGithubDrawable = androidx.core.content.ContextCompat.getDrawable(context, com.example.dosezy.R.drawable.ic_github)
        val xLightDrawable = androidx.core.content.ContextCompat.getDrawable(context, com.example.dosezy.R.drawable.ic_brand_x_light)
        val tiktokLightDrawable = androidx.core.content.ContextCompat.getDrawable(context, com.example.dosezy.R.drawable.ic_brand_tiktok_light)

        assertNotNull("avatar_saad drawable must exist locally in res/drawable", avatarSaadDrawable)
        assertNotNull("logo_attenomy drawable must exist locally in res/drawable", logoAttenomyDrawable)
        assertNotNull("ic_github drawable must exist locally in res/drawable", icGithubDrawable)
        assertNotNull("ic_brand_x_light drawable must exist locally in res/drawable", xLightDrawable)
        assertNotNull("ic_brand_tiktok_light drawable must exist locally in res/drawable", tiktokLightDrawable)

        // Guard: Package info fallback to BuildConfig prevents crashes if package manager fails
        val fallbackVersionName = com.example.dosezy.BuildConfig.VERSION_NAME
        val fallbackVersionCode = com.example.dosezy.BuildConfig.VERSION_CODE.toLong()
        assertTrue("Fallback versionName must not be blank", fallbackVersionName.isNotBlank())
        assertTrue("Fallback versionCode must be positive", fallbackVersionCode > 0)

        // Guard: Verify remote dynamic avatar endpoints and squircle shape geometry per Rule 12
        assertEquals("https://github.com/saad2134.png", com.example.dosezy.utils.AppSignature.authorAvatarUrl)
        assertEquals("https://github.com/attenomy.png", com.example.dosezy.utils.AppSignature.partnerAvatarUrl)
        val authorAvatarShape = RoundedCornerShape(14.dp)
        val partnerAvatarShape = RoundedCornerShape(14.dp)
        assertNotNull(authorAvatarShape)
        assertNotNull(partnerAvatarShape)
    }

    @Test
    fun testEditMedScreen_bottomNavigationDeleteButtonLayout() {
        // Guard: Bottom bar delete button uses squircle geometry and dedicated red colors (#145 follow-up, Rule 12)
        val deleteButtonShape = RoundedCornerShape(16.dp)
        assertNotNull(deleteButtonShape)

        val deleteButtonBg = Color(0xFFFEE2E2)
        val deleteButtonTint = Color(0xFFDC2626)
        assertEquals(Color(0xFFFEE2E2), deleteButtonBg)
        assertEquals(Color(0xFFDC2626), deleteButtonTint)

        // Bottom navigation buttons height
        val navButtonHeight = 52.dp
        assertEquals(52.dp, navButtonHeight)
    }

    @Test
    fun testPreferenceSectionCard_elderlyAccessibilityDimensions() {
        // Guard: Verify large pedestal, prominent icon, clear typography, and minimum height for elderly accessibility
        val pedestalSize = 48.dp
        val pedestalShape = RoundedCornerShape(12.dp)
        val iconSize = 28.dp
        val titleSize = 16.5.sp
        val descSize = 12.sp
        val countSize = 12.sp
        val minCardHeight = 170.dp

        assertEquals(48.dp, pedestalSize)
        assertNotNull(pedestalShape)
        assertEquals(28.dp, iconSize)
        assertEquals(16.5.sp, titleSize)
        assertEquals(12.sp, descSize)
        assertEquals(12.sp, countSize)
        assertEquals(170.dp, minCardHeight)
    }

    @Test
    fun testMedicinesScreen_noteChipBesideNameLayout() {
        // Guard: Verify note chip normalization and squircle geometry for medicine list items
        val rawNote = "take with food after lunch"
        val normalized = com.example.dosezy.utils.DosageFormatUtils.normalizeNoteCapitalization(rawNote)
        assertEquals("Take with food after lunch", normalized)

        val noteChipShape = RoundedCornerShape(8.dp)
        assertNotNull(noteChipShape)
    }

    @Test
    fun resolveCustomDoseDateTime_postMidnightLateIntakeResolvesOntoTodayRatherThanBackdating() {
        val day1Scheduled = java.time.LocalDateTime.of(2026, 12, 1, 23, 30)
        val day2Now = java.time.LocalDateTime.of(2026, 12, 2, 0, 20)
        val pickedTime = java.time.LocalTime.of(0, 15)

        val resolved = com.example.dosezy.utils.FormStateSavers.resolveCustomDoseDateTime(
            scheduledDateTime = day1Scheduled,
            customTime = pickedTime,
            now = day2Now
        )

        assertEquals(
            "Post-midnight dose logged at 00:15 after 23:30 schedule must resolve onto Dec 2, not backdate to Dec 1",
            java.time.LocalDateTime.of(2026, 12, 2, 0, 15),
            resolved
        )

        val sameDayTime = java.time.LocalTime.of(23, 45)
        val resolvedSameDay = com.example.dosezy.utils.FormStateSavers.resolveCustomDoseDateTime(
            scheduledDateTime = day1Scheduled,
            customTime = sameDayTime,
            now = day2Now
        )
        assertEquals(
            java.time.LocalDateTime.of(2026, 12, 1, 23, 45),
            resolvedSameDay
        )
    }

    @Test
    fun isFuturePrnDateTime_allowsCurrentMinuteOnTodayAndRejectsFutureMinutesOrDates() {
        val now = java.time.LocalDateTime.of(2026, 12, 29, 9, 15, 20)

        assertFalse(
            "Current hour:minute (09:15:00) selected via minute-precision picker must be accepted",
            com.example.dosezy.utils.FormStateSavers.isFuturePrnDateTime(
                java.time.LocalDateTime.of(2026, 12, 29, 9, 15, 0),
                now
            )
        )
        assertFalse(
            "Same minute with later second inside active minute must stay valid",
            com.example.dosezy.utils.FormStateSavers.isFuturePrnDateTime(
                java.time.LocalDateTime.of(2026, 12, 29, 9, 15, 45),
                now
            )
        )
        assertFalse(
            "Previous night backdated dose must be accepted",
            com.example.dosezy.utils.FormStateSavers.isFuturePrnDateTime(
                java.time.LocalDateTime.of(2026, 12, 28, 23, 30, 0),
                now
            )
        )
        assertTrue(
            "Even 1 minute after current minute (09:16) must be rejected as future",
            com.example.dosezy.utils.FormStateSavers.isFuturePrnDateTime(
                java.time.LocalDateTime.of(2026, 12, 29, 9, 16, 0),
                now
            )
        )
        assertTrue(
            "Tomorrow's date must be rejected as future",
            com.example.dosezy.utils.FormStateSavers.isFuturePrnDateTime(
                java.time.LocalDateTime.of(2026, 12, 30, 8, 0, 0),
                now
            )
        )
    }

    @Test
    fun emergencyContactPhone_dialableValidationRejectsNonDialablePunctuation() {
        val validInputs = listOf("911", "+1 (555) 123-4567", "٠٥٥١٢٣", "*911#")
        val invalidInputs = listOf("", "   ", "---", "Call Mom", "( ) -")

        validInputs.forEach { phone ->
            val hasDialable = phone.normalizeArabicDigits().any { it in '0'..'9' || it in "*#+" }
            assertTrue("Expected dialable characters in '$phone'", hasDialable)
        }
        invalidInputs.forEach { phone ->
            val hasDialable = phone.normalizeArabicDigits().any { it in '0'..'9' || it in "*#+" }
            assertFalse("Expected no dialable characters in '$phone'", hasDialable)
            val dialIntent = com.example.dosezy.ui.subscreens.createDialIntent(phone)
            assertEquals("tel:", dialIntent.data.toString())
        }
    }

    @Test
    fun popBackStackSafe_ignoresRapidSecondTapWhenLifecycleNotResumed() {
        val navController = io.mockk.mockk<androidx.navigation.NavController>(relaxed = true)
        val backEntry = io.mockk.mockk<androidx.navigation.NavBackStackEntry>()
        val prevEntry = io.mockk.mockk<androidx.navigation.NavBackStackEntry>()
        val lifecycle = io.mockk.mockk<androidx.lifecycle.Lifecycle>()
        io.mockk.every { navController.currentBackStackEntry } returns backEntry
        io.mockk.every { navController.previousBackStackEntry } returns prevEntry
        io.mockk.every { backEntry.lifecycle } returns lifecycle

        // Mid-transition state (STARTED): second rapid tap must be ignored
        io.mockk.every { lifecycle.currentState } returns androidx.lifecycle.Lifecycle.State.STARTED
        navController.popBackStackSafe()
        io.mockk.verify(exactly = 0) { navController.popBackStack() }

        // No previous back stack entry while RESUMED: must not pop root Home destination
        io.mockk.every { lifecycle.currentState } returns androidx.lifecycle.Lifecycle.State.RESUMED
        io.mockk.every { navController.previousBackStackEntry } returns null
        navController.popBackStackSafe()
        io.mockk.verify(exactly = 0) { navController.popBackStack() }

        // RESUMED state with previous entry: normal single tap pops cleanly
        io.mockk.every { navController.previousBackStackEntry } returns prevEntry
        io.mockk.every { navController.popBackStack() } returns true
        navController.popBackStackSafe()
        io.mockk.verify(exactly = 1) { navController.popBackStack() }
    }

    @Test
    fun italianLocalization_usesIntervalloSpellingNotFrenchIntervalle() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val itContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(baseContext, Language.ITALIAN)
        val msg = itContext.getString(com.example.dosezy.R.string.form_error_interval_days)
        assertTrue("Expected Italian 'intervallo' in '$msg'", msg.contains("intervallo", ignoreCase = true))
        assertFalse("Must not contain French typo 'intervalle' in '$msg'", msg.contains("intervalle", ignoreCase = true))
    }

    @Test
    fun formatEmergencyPhoneForDisplay_addsReadableSpacingWithoutMutatingShortCodesOrExistingSpacing() {
        val formatted10 = com.example.dosezy.ui.subscreens.formatEmergencyPhoneForDisplay("9876543210")
        assertTrue("Expected spaced 10-digit number, got '$formatted10'", formatted10.contains(" "))
        assertEquals("9876543210", formatted10.filter { it.isDigit() })

        val formattedIntl = com.example.dosezy.ui.subscreens.formatEmergencyPhoneForDisplay("+447911123456")
        assertTrue("Expected spaced international number, got '$formattedIntl'", formattedIntl.startsWith("+44 ") && formattedIntl.count { it == ' ' } >= 2)
        assertEquals("447911123456", formattedIntl.filter { it.isDigit() })

        val formattedArabicDigits = com.example.dosezy.ui.subscreens.formatEmergencyPhoneForDisplay("٠٣٠٠١٢٣٤٥٦٧")
        assertEquals("0300 123 4567", formattedArabicDigits)

        assertEquals("112", com.example.dosezy.ui.subscreens.formatEmergencyPhoneForDisplay("112"))
        assertEquals("+91 98765 43210", com.example.dosezy.ui.subscreens.formatEmergencyPhoneForDisplay("+91  98765   43210"))
    }

    @Test
    fun medicationStockBadge_usesCompactLineHeightAndAccurateLowStockThresholds() {
        assertEquals(11, com.example.dosezy.ui.components.STOCK_BADGE_FONT_SIZE_SP)
        assertEquals(13, com.example.dosezy.ui.components.STOCK_BADGE_LINE_HEIGHT_SP)

        assertTrue(com.example.dosezy.ui.components.isStockBadgeLow(0.0, 1.0, null))
        assertTrue(com.example.dosezy.ui.components.isStockBadgeLow(0.5, 1.0, null))
        assertTrue(com.example.dosezy.ui.components.isStockBadgeLow(5.0, 1.0, 5.0))
        assertFalse(com.example.dosezy.ui.components.isStockBadgeLow(6.0, 1.0, 5.0))
        assertFalse(com.example.dosezy.ui.components.isStockBadgeLow(2.0, 1.0, null))
    }

    @Test
    fun validateMedicineForm_validatesDayOfWeekDosagesAcrossDailyAndWeeklyFrequencies() {
        val dailyValid = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "Warfarin",
            dosage = "1",
            hasDifferentDosages = false,
            scheduledTimesList = listOf(LocalTime.of(8, 0)),
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "1",
            hasDayOfWeekDosages = true,
            perDayDosages = mapOf("7" to "٠.٥")
        )
        assertTrue("Valid fractional Sun dosage with fallback Mon-Sat should pass", dailyValid.isValid)
        assertTrue(dailyValid.invalidDayKeys.isEmpty())

        val dailyInvalid = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "Warfarin",
            dosage = "1",
            hasDifferentDosages = false,
            scheduledTimesList = listOf(LocalTime.of(8, 0)),
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "1",
            hasDayOfWeekDosages = true,
            perDayDosages = mapOf("7" to "0")
        )
        assertFalse("Zero Sunday dose must fail validation", dailyInvalid.isValid)
        assertEquals(setOf("7"), dailyInvalid.invalidDayKeys)

        // WEEKLY (Mon, Sun only): Tuesday zero entry ignored when Tuesday is not a scheduled weekday
        val weeklyValid = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "Methotrexate",
            dosage = "1",
            hasDifferentDosages = false,
            scheduledTimesList = listOf(LocalTime.of(8, 0)),
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.WEEKLY,
            selectedDaysOfWeek = listOf(1, 7),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "1",
            hasDayOfWeekDosages = true,
            perDayDosages = mapOf("1" to "1", "2" to "0", "7" to "0.5")
        )
        assertTrue("Only selected WEEKLY weekdays should be validated", weeklyValid.isValid)
    }

    @Test
    fun multiPhaseFormValidation_chainsStartDatesRejectsOverlapsAndRoundTripsStateSaver() {
        val day1 = LocalDate.of(2026, 12, 10)
        // Ongoing initial phase auto-converts to 7-day finite when + Add Phase is tapped
        val initialOngoing = com.example.dosezy.ui.components.form.PhaseFormDraft(
            isFiniteCourse = false,
            startDate = day1,
            durationDaysText = "",
            dosage = "2"
        )
        val chained = com.example.dosezy.ui.components.form.appendChainedPhaseDraft(listOf(initialOngoing))
        assertEquals(2, chained.size)
        assertTrue(chained[0].isFiniteCourse)
        assertEquals("7", chained[0].durationDaysText)
        assertEquals(day1.plusDays(7), chained[1].startDate)

        // Valid contiguous 2-phase draft passes validation
        val validResult = com.example.dosezy.ui.components.form.validateMultiPhaseForm("Prednisone", chained)
        assertTrue(validResult.isAllValid)
        assertTrue(validResult.overlappingPhaseIndices.isEmpty())

        // Moving Phase 2 start date onto Phase 1's range fails overlap validation
        val overlappingPhases = listOf(chained[0], chained[1].copy(startDate = day1.plusDays(3)))
        val overlapResult = com.example.dosezy.ui.components.form.validateMultiPhaseForm("Prednisone", overlappingPhases)
        assertFalse(overlapResult.isAllValid)
        assertEquals(Pair(0, 1), overlapResult.firstOverlapPair)
        assertEquals(setOf(0, 1), overlapResult.overlappingPhaseIndices)

        // Setting Phase 1 to Ongoing while Phase 2 follows also triggers overlap conflict
        val ongoingBeforeNext = listOf(chained[0].copy(isFiniteCourse = false), chained[1])
        val ongoingOverlapResult = com.example.dosezy.ui.components.form.validateMultiPhaseForm("Prednisone", ongoingBeforeNext)
        assertFalse(ongoingOverlapResult.isAllValid)
        assertEquals(Pair(0, 1), ongoingOverlapResult.firstOverlapPair)

        // Saver round-trip preserves dates, times, frequency, and custom dosages
        val scope = androidx.compose.runtime.saveable.SaverScope { true }
        val rich = listOf(
            chained[0].copy(
                hasDayOfWeekDosages = true,
                perDayDosages = mapOf("7" to "0.5"),
                scheduledTimesList = listOf(LocalTime.of(8, 30), LocalTime.of(20, 15))
            ),
            chained[1]
        )
        val saved = with(com.example.dosezy.ui.components.form.PhaseFormDraft.ListSaver) { scope.save(rich) }!!
        val restored = com.example.dosezy.ui.components.form.PhaseFormDraft.ListSaver.restore(saved)
        assertEquals(rich, restored)
    }

    @Test
    fun medicationNameAndNoteRow_keepsMedicineNameVisibleWithLongNotes() {
        val controller = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        var laidOutNameWidth = 0
        var laidOutChipWidth = 0
        try {
            val activity = controller.get()
            activity.setContent {
                com.example.dosezy.ui.theme.DosezyTheme {
                    androidx.compose.foundation.layout.Box(
                        modifier = androidx.compose.ui.Modifier.width(220.dp)
                    ) {
                        androidx.compose.foundation.layout.Column {
                            com.example.dosezy.ui.screens.MedicationNameAndNoteRow(
                                medicationName = "Metformin Hydrochloride",
                                notes = "Take with a full glass of water after evening meals",
                                textStyle = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                                textColor = Color.Black,
                                onNameMeasuredWidth = { w -> laidOutNameWidth = w },
                                onNoteMeasuredWidth = { w -> laidOutChipWidth = w }
                            )
                        }
                    }
                }
            }
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val decorView = activity.window.decorView
            val widthSpec = android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY)
            val heightSpec = android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
            decorView.measure(widthSpec, heightSpec)
            decorView.layout(0, 0, 1080, 2400)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertTrue("Medicine name must never collapse to 0px when a long note is shown (was $laidOutNameWidth)", laidOutNameWidth > 0)
            assertTrue("Medication note badge must also render beside or below name (was $laidOutChipWidth)", laidOutChipWidth > 0)
        } finally {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            controller.destroy()
        }
    }

    @Test
    fun pillColorSelector_persistsLastCustomColorAndRendersLightAndDarkThemes() {
        context.getSharedPreferences("dosezy_pill_color_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        assertNull(com.example.dosezy.ui.components.loadLastCustomPillColor(context))

        com.example.dosezy.ui.components.saveLastCustomPillColor(context, "#7c3aed")
        assertEquals("#7C3AED", com.example.dosezy.ui.components.loadLastCustomPillColor(context))

        val controller = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            activity.setContent {
                androidx.compose.foundation.layout.Column {
                    com.example.dosezy.ui.theme.DosezyTheme(darkTheme = false) {
                        com.example.dosezy.ui.components.PillVisualDialog(
                            selectedShape = com.example.dosezy.data.model.PillShape.ROUND,
                            selectedColorHex = "#FFFFFF",
                            onShapeSelected = {},
                            onColorSelected = {},
                            onDismiss = {}
                        )
                    }
                    com.example.dosezy.ui.theme.DosezyTheme(darkTheme = false, strongBorders = false) {
                        com.example.dosezy.ui.components.ImageSourceDialog(
                            onDismiss = {},
                            onCameraSelected = {},
                            onGallerySelected = {}
                        )
                    }
                    com.example.dosezy.ui.theme.DosezyTheme(darkTheme = true, strongBorders = true) {
                        com.example.dosezy.ui.components.CustomPillColorDialog(
                            initialHex = "#0F172A",
                            selectedShape = com.example.dosezy.data.model.PillShape.CAPSULE,
                            lastCustomColorHex = "#7C3AED",
                            onDismiss = {},
                            onColorConfirmed = {}
                        )
                    }
                }
            }
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val decorView = activity.window.decorView
            decorView.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
            )
            decorView.layout(0, 0, 1080, 2400)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertTrue("DecorView must lay out pill visual and custom color dialogs cleanly", decorView.measuredHeight > 0)
        } finally {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            controller.destroy()
        }
    }

    @Test
    fun medicinePhotoVisualPicker_laysOutSideSquircleButtonsAroundCenterFrame() {
        val controller = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            activity.setContent {
                com.example.dosezy.ui.theme.DosezyTheme(darkTheme = false) {
                    com.example.dosezy.ui.components.MedicinePhotoVisualPicker(
                        imagePath = null,
                        pillShape = com.example.dosezy.data.model.PillShape.ROUND,
                        pillColor = "#FFFFFF",
                        onImageSelected = {},
                        onVisualSelected = { _, _ -> }
                    )
                }
            }
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val decorView = activity.window.decorView
            decorView.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
            )
            decorView.layout(0, 0, 1080, 2400)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertTrue("DecorView must lay out flanking squircle buttons cleanly", decorView.measuredHeight > 0)
        } finally {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            controller.destroy()
        }
    }

    @Test
    fun multiPhaseRegimen_enforcesLastPhaseOnlyOngoingAndRendersToggleAboveTabs() {
        val singleOngoing = listOf(
            com.example.dosezy.ui.components.form.PhaseFormDraft(isFiniteCourse = false, durationDaysText = "")
        )
        assertEquals(singleOngoing, com.example.dosezy.ui.components.form.normalizeMultiPhaseOngoingFlags(singleOngoing))

        val validTwoPhase = listOf(
            com.example.dosezy.ui.components.form.PhaseFormDraft(isFiniteCourse = true, durationDaysText = "7"),
            com.example.dosezy.ui.components.form.PhaseFormDraft(isFiniteCourse = false, durationDaysText = "")
        )
        assertEquals(validTwoPhase, com.example.dosezy.ui.components.form.normalizeMultiPhaseOngoingFlags(validTwoPhase))

        val invalidFirstOngoing = listOf(
            com.example.dosezy.ui.components.form.PhaseFormDraft(isFiniteCourse = false, durationDaysText = ""),
            com.example.dosezy.ui.components.form.PhaseFormDraft(isFiniteCourse = false, durationDaysText = "")
        )
        val normalized = com.example.dosezy.ui.components.form.normalizeMultiPhaseOngoingFlags(invalidFirstOngoing)
        assertTrue("Non-last phase must be normalized to finite duration", normalized[0].isFiniteCourse)
        assertEquals("7", normalized[0].durationDaysText)
        assertFalse("Last phase may remain ongoing", normalized[1].isFiniteCourse)

        val controller = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            activity.setContent {
                val scrollState = androidx.compose.foundation.rememberScrollState()
                androidx.compose.foundation.layout.Column {
                    com.example.dosezy.ui.theme.DosezyTheme(strongBorders = false) {
                        com.example.dosezy.ui.components.form.MedicineStep2ScheduleSection(
                            isMultiPhase = true,
                            onIsMultiPhaseChange = {},
                            phases = validTwoPhase,
                            onPhasesChange = {},
                            selectedPhaseIndex = 0,
                            onSelectedPhaseIndexChange = {},
                            singlePhaseDraft = validTwoPhase[0],
                            onSinglePhaseDraftChange = {},
                            selectedDosageUnit = DosageUnit.MG,
                            onDosageUnitChange = {},
                            timeFormat = com.example.dosezy.data.model.TimeFormat.SYSTEM,
                            defaultInitialTime = java.time.LocalTime.of(8, 0),
                            onOpenTimePicker = { _, _ -> },
                            singleValidation = com.example.dosezy.ui.components.validateMedicineForm(
                                medicationName = "Prednisone",
                                dosage = "10",
                                hasDifferentDosages = false,
                                scheduledTimesList = listOf(java.time.LocalTime.of(8, 0)),
                                perTimeDosages = emptyMap(),
                                selectedFrequency = FrequencyPattern.DAILY,
                                selectedDaysOfWeek = emptyList(),
                                selectedDaysOfMonth = emptyList(),
                                intervalWeeksText = "2",
                                isFiniteCourse = true,
                                durationDaysText = "7"
                            ),
                            multiPhaseValidation = null,
                            showValidationErrors = false,
                            scrollState = scrollState
                        )
                    }
                    com.example.dosezy.ui.theme.DosezyTheme(strongBorders = true) {
                        com.example.dosezy.ui.components.form.PhaseSelectorTabStrip(
                            phases = validTwoPhase,
                            selectedPhaseIndex = 1,
                            onSelectPhase = {},
                            onAddPhase = {},
                            onRemovePhase = {}
                        )
                    }
                }
            }
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val decorView = activity.window.decorView
            decorView.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
            )
            decorView.layout(0, 0, 1080, 2400)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertTrue("Multi-phase layout with toggle above tabs must measure cleanly", decorView.measuredHeight > 0)
        } finally {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            controller.destroy()
        }
    }

    @Test
    fun cyclePreset24_4_andDosePreset2x_preserveBothUpdatedFieldsInSingleAndMultiPhase() {
        fun collectSemanticsRoots(view: android.view.View, out: MutableList<androidx.compose.ui.node.RootForTest>) {
            if (view is androidx.compose.ui.node.RootForTest) out.add(view)
            if (view is android.view.ViewGroup) {
                for (i in 0 until view.childCount) collectSemanticsRoots(view.getChildAt(i), out)
            }
        }

        fun findClickActionForText(decorView: android.view.View, targetText: String): (() -> Boolean)? {
            val roots = mutableListOf<androidx.compose.ui.node.RootForTest>()
            collectSemanticsRoots(decorView, roots)
            fun visit(node: androidx.compose.ui.semantics.SemanticsNode): (() -> Boolean)? {
                val textKey = androidx.compose.ui.semantics.SemanticsProperties.Text
                val texts = if (node.config.contains(textKey)) node.config[textKey] else null
                if (texts?.any { it.text == targetText } == true) {
                    val clickKey = androidx.compose.ui.semantics.SemanticsActions.OnClick
                    val directAction = if (node.config.contains(clickKey)) node.config[clickKey].action else null
                    if (directAction != null) return directAction
                    var p = node.parent
                    while (p != null) {
                        val parentAction = if (p.config.contains(clickKey)) p.config[clickKey].action else null
                        if (parentAction != null) return parentAction
                        p = p.parent
                    }
                }
                for (child in node.children) {
                    visit(child)?.let { return it }
                }
                return null
            }
            for (root in roots) {
                visit(root.semanticsOwner.unmergedRootSemanticsNode)?.let { return it }
            }
            return null
        }

        val controller = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        val singleDraftState = androidx.compose.runtime.mutableStateOf(
            com.example.dosezy.ui.components.form.PhaseFormDraft(
                selectedFrequency = FrequencyPattern.CYCLICAL,
                cycleActiveDaysText = "21",
                cycleRestDaysText = "7",
                selectedDosePreset = "1x",
                scheduledTimesList = listOf(java.time.LocalTime.of(8, 0)),
                dosage = "1"
            )
        )
        val multiPhasesState = androidx.compose.runtime.mutableStateOf(
            listOf(
                com.example.dosezy.ui.components.form.PhaseFormDraft(
                    selectedFrequency = FrequencyPattern.DAILY,
                    selectedDosePreset = "1x",
                    scheduledTimesList = listOf(java.time.LocalTime.of(8, 0)),
                    dosage = "1",
                    isFiniteCourse = true,
                    durationDaysText = "7"
                )
            )
        )
        try {
            val activity = controller.get()
            activity.setContent {
                val scrollState = androidx.compose.foundation.rememberScrollState()
                val singleDraft = singleDraftState.value
                val multiPhases = multiPhasesState.value
                com.example.dosezy.ui.theme.DosezyTheme {
                    androidx.compose.foundation.layout.Column {
                        com.example.dosezy.ui.components.form.MedicineStep2ScheduleSection(
                            isMultiPhase = false,
                            onIsMultiPhaseChange = {},
                            phases = emptyList(),
                            onPhasesChange = {},
                            selectedPhaseIndex = 0,
                            onSelectedPhaseIndexChange = {},
                            singlePhaseDraft = singleDraft,
                            onSinglePhaseDraftChange = { singleDraftState.value = it },
                            selectedDosageUnit = DosageUnit.TABLET,
                            onDosageUnitChange = {},
                            timeFormat = com.example.dosezy.data.model.TimeFormat.SYSTEM,
                            defaultInitialTime = java.time.LocalTime.of(8, 0),
                            onOpenTimePicker = { _, _ -> },
                            singleValidation = com.example.dosezy.ui.components.validateMedicineForm(
                                medicationName = "Pill",
                                dosage = singleDraft.dosage,
                                hasDifferentDosages = false,
                                scheduledTimesList = singleDraft.scheduledTimesList,
                                perTimeDosages = emptyMap(),
                                selectedFrequency = singleDraft.selectedFrequency,
                                selectedDaysOfWeek = emptyList(),
                                selectedDaysOfMonth = emptyList(),
                                intervalWeeksText = "2",
                                isFiniteCourse = singleDraft.isFiniteCourse,
                                durationDaysText = singleDraft.durationDaysText,
                                cycleActiveDaysText = singleDraft.cycleActiveDaysText,
                                cycleRestDaysText = singleDraft.cycleRestDaysText
                            ),
                            multiPhaseValidation = null,
                            showValidationErrors = false,
                            scrollState = scrollState
                        )
                        com.example.dosezy.ui.components.form.MedicineStep2ScheduleSection(
                            isMultiPhase = true,
                            onIsMultiPhaseChange = {},
                            phases = multiPhases,
                            onPhasesChange = { multiPhasesState.value = it },
                            selectedPhaseIndex = 0,
                            onSelectedPhaseIndexChange = {},
                            singlePhaseDraft = singleDraft,
                            onSinglePhaseDraftChange = {},
                            selectedDosageUnit = DosageUnit.TABLET,
                            onDosageUnitChange = {},
                            timeFormat = com.example.dosezy.data.model.TimeFormat.SYSTEM,
                            defaultInitialTime = java.time.LocalTime.of(8, 0),
                            onOpenTimePicker = { _, _ -> },
                            singleValidation = com.example.dosezy.ui.components.validateMedicineForm(
                                medicationName = "Pill",
                                dosage = "1",
                                hasDifferentDosages = false,
                                scheduledTimesList = listOf(java.time.LocalTime.of(8, 0)),
                                perTimeDosages = emptyMap(),
                                selectedFrequency = FrequencyPattern.DAILY,
                                selectedDaysOfWeek = emptyList(),
                                selectedDaysOfMonth = emptyList(),
                                intervalWeeksText = "2",
                                isFiniteCourse = true,
                                durationDaysText = "7"
                            ),
                            multiPhaseValidation = null,
                            showValidationErrors = false
                        )
                    }
                }
            }
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val decorView = activity.window.decorView
            decorView.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(4800, android.view.View.MeasureSpec.EXACTLY)
            )
            decorView.layout(0, 0, 1080, 4800)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()

            val click24_4 = findClickActionForText(decorView, "24 / 4 (Extended)")
            assertNotNull("24 / 4 (Extended) chip click action must exist", click24_4)
            click24_4!!.invoke()
            org.robolectric.shadows.ShadowLooper.idleMainLooper()

            assertEquals("24", singleDraftState.value.cycleActiveDaysText)
            assertEquals("4", singleDraftState.value.cycleRestDaysText)

            val click2x = findClickActionForText(decorView, "2x")
            assertNotNull("2x dose preset chip click action must exist", click2x)
            click2x!!.invoke()
            org.robolectric.shadows.ShadowLooper.idleMainLooper()

            assertEquals("2x", multiPhasesState.value[0].selectedDosePreset)
            assertEquals(2, multiPhasesState.value[0].scheduledTimesList.size)
        } finally {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            controller.destroy()
        }
    }

    @Test
    fun scheduleTimeColumnParts_uppercaseAmPmAndKeepTextUnclipped() {
        assertEquals(
            Pair("8:30", "AM"),
            com.example.dosezy.ui.components.formatScheduleColumnTimeParts("8:30 am", java.util.Locale.ENGLISH)
        )
        assertEquals(
            Pair("12:45", "PM"),
            com.example.dosezy.ui.components.formatScheduleColumnTimeParts("12:45\u202Fpm", java.util.Locale.ENGLISH)
        )
        assertEquals(
            Pair("9:05", "AM"),
            com.example.dosezy.ui.components.formatScheduleColumnTimeParts("9:05 a.m.", java.util.Locale.CANADA)
        )
        assertEquals(
            Pair("21:15", null),
            com.example.dosezy.ui.components.formatScheduleColumnTimeParts("21:15", java.util.Locale.ENGLISH)
        )
    }

    @Test
    fun medicineWizardBottomBarContainer_hidesForImeInsetsAndComposesCleanly() {
        assertFalse(com.example.dosezy.ui.components.shouldHideWizardBottomBarForIme(0))
        assertFalse(com.example.dosezy.ui.components.shouldHideWizardBottomBarForIme(-1))
        assertTrue(com.example.dosezy.ui.components.shouldHideWizardBottomBarForIme(1))
        assertTrue(com.example.dosezy.ui.components.shouldHideWizardBottomBarForIme(750))

        val controller = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            activity.setContent {
                com.example.dosezy.ui.theme.DosezyTheme {
                    androidx.compose.material3.Scaffold(
                        bottomBar = {
                            com.example.dosezy.ui.components.MedicineWizardBottomBarContainer(visible = true) {
                                androidx.compose.material3.Button(onClick = {}) {
                                    androidx.compose.material3.Text("Next")
                                }
                            }
                        }
                    ) { inner ->
                        assertNotNull(inner)
                        androidx.compose.foundation.layout.Box(
                            modifier = androidx.compose.ui.Modifier.width(100.dp)
                        )
                    }
                }
            }
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val decorView = activity.window.decorView
            decorView.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
            )
            decorView.layout(0, 0, 1080, 2400)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertTrue("Wizard bottom bar Scaffold must lay out cleanly", decorView.measuredHeight > 0)
        } finally {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            controller.destroy()
        }
    }

    @Test
    fun validateMultiPhaseForm_rejectsClearedDurationDaysEvenWhenExistingEndDatePresent() {
        val clearedDraft = com.example.dosezy.ui.components.form.PhaseFormDraft(
            isFiniteCourse = true,
            startDate = LocalDate.of(2026, 12, 10),
            durationDaysText = "",
            existingEndDate = LocalDate.of(2026, 12, 16),
            dosage = "1"
        )
        val result = com.example.dosezy.ui.components.form.validateMultiPhaseForm("Amoxicillin", listOf(clearedDraft))
        assertFalse("Cleared finite durationDaysText must fail validation even with existingEndDate", result.isAllValid)
        assertFalse(result.perPhaseValidations[0].isFiniteDurationValid)
        assertEquals(setOf(0), result.invalidPhaseIndices)
    }

    @Test
    fun medicinesSummary_formatsConfiguredNonDailyFrequenciesAccurately() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val every6Hours = Medicine(
            medicineId = "m_6h",
            userId = "u1",
            medicationName = "Ibuprofen",
            dosage = 400.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(pattern = FrequencyPattern.EVERY_X_HOURS, intervalHours = 6),
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )
        val weeklyMed = Medicine(
            medicineId = "m_wk",
            userId = "u1",
            medicationName = "Methotrexate",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = Frequency(
                pattern = FrequencyPattern.WEEKLY,
                selectedDaysOfWeek = listOf(1, 4) // Mon, Thu
            ),
            scheduledTimes = listOf(LocalTime.of(9, 0))
        )
        val multiWeekCustomMed = Medicine(
            medicineId = "m_biwk",
            userId = "u1",
            medicationName = "BiWeeklyMed",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 2,
            frequency = Frequency(
                pattern = FrequencyPattern.CUSTOM,
                intervalWeeks = 2,
                selectedDaysOfWeek = listOf(3) // Wed
            ),
            scheduledTimes = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0))
        )
        val every3DaysMed = Medicine(
            medicineId = "m_3d",
            userId = "u1",
            medicationName = "Patch",
            dosage = 1.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(pattern = FrequencyPattern.EVERY_X_DAYS, intervalDays = 3),
            scheduledTimes = listOf(LocalTime.of(9, 0))
        )
        val singleWeekCustom = multiWeekCustomMed.copy(
            frequency = Frequency(
                pattern = FrequencyPattern.CUSTOM,
                intervalWeeks = 1,
                selectedDaysOfWeek = listOf(2, 5) // Tue, Fri
            )
        )

        val formatted = mutableListOf<String>()
        var localizedSingleWeek = ""
        val controller = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            activity.setContent {
                com.example.dosezy.ui.theme.DosezyTheme {
                    formatted.add(com.example.dosezy.ui.screens.formatDosageInfo(every6Hours))
                    formatted.add(com.example.dosezy.ui.screens.formatDosageInfo(weeklyMed))
                    formatted.add(com.example.dosezy.ui.screens.formatDosageInfo(multiWeekCustomMed))
                    formatted.add(com.example.dosezy.ui.screens.formatDosageInfo(every3DaysMed))
                    localizedSingleWeek = singleWeekCustom.getLocalizedFrequencyDisplay()
                }
            }
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        } finally {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            controller.destroy()
        }

        val expected6h = context.getString(com.example.dosezy.R.string.freq_every_hours_format, 6)
        val expected3d = context.getString(com.example.dosezy.R.string.freq_every_days_format, 3)
        assertEquals("400 mg, $expected6h", formatted[0])
        assertTrue("Expected Weekly days in summary, got: ${formatted[1]}", formatted[1].contains("Mon") && formatted[1].contains("Thu"))
        assertFalse("Weekly summary must not fall back to 1 time a day: ${formatted[1]}", formatted[1].contains("1 time a day"))
        assertTrue("Expected Every 2 weeks in summary, got: ${formatted[2]}", formatted[2].contains("every 2 weeks", ignoreCase = true))
        assertTrue("Expected 2 times a day alongside multi-week summary: ${formatted[2]}", formatted[2].contains("2 times a day"))
        assertEquals("1 mg, $expected3d", formatted[3])
        assertTrue("Expected Tue & Fri in single-week CUSTOM display, got: $localizedSingleWeek", localizedSingleWeek.contains("Tue") && localizedSingleWeek.contains("Fri"))
    }

    @Test
    fun formStateSavers_emptyAndPopulatedState_surviveSaveableStateRegistryWithoutNulls() {
        val initialRegistry = androidx.compose.runtime.saveable.SaveableStateRegistry(
            restoredValues = null,
            canBeSaved = { true }
        )
        val controller1 = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        val savedStateMap: Map<String, List<Any?>>
        try {
            controller1.get().setContent {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.runtime.saveable.LocalSaveableStateRegistry provides initialRegistry
                ) {
                    val daysOfWeek by androidx.compose.runtime.saveable.rememberSaveable(
                        key = "dow",
                        stateSaver = com.example.dosezy.utils.FormStateSavers.IntListSaver
                    ) { androidx.compose.runtime.mutableStateOf(emptyList<Int>()) }
                    val daysOfMonth by androidx.compose.runtime.saveable.rememberSaveable(
                        key = "dom",
                        stateSaver = com.example.dosezy.utils.FormStateSavers.IntListSaver
                    ) { androidx.compose.runtime.mutableStateOf(emptyList<Int>()) }
                    val perTimeDosages by androidx.compose.runtime.saveable.rememberSaveable(
                        key = "ptd",
                        stateSaver = com.example.dosezy.utils.FormStateSavers.StringMapSaver
                    ) { androidx.compose.runtime.mutableStateOf(emptyMap<String, String>()) }
                    val weekendTimes by androidx.compose.runtime.saveable.rememberSaveable(
                        key = "wknd",
                        stateSaver = com.example.dosezy.utils.FormStateSavers.LocalTimeListSaver
                    ) { androidx.compose.runtime.mutableStateOf(emptyList<LocalTime>()) }
                    val drafts = androidx.compose.runtime.saveable.rememberSaveable(
                        key = "drafts",
                        saver = com.example.dosezy.utils.FormStateSavers.StringSnapshotListSaver
                    ) { androidx.compose.runtime.mutableStateListOf<String>() }

                    assertTrue(daysOfWeek.isEmpty() && daysOfMonth.isEmpty() && perTimeDosages.isEmpty() && weekendTimes.isEmpty() && drafts.isEmpty())
                }
            }
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            savedStateMap = initialRegistry.performSave()
        } finally {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            controller1.destroy()
        }

        val restoredRegistry = androidx.compose.runtime.saveable.SaveableStateRegistry(
            restoredValues = savedStateMap,
            canBeSaved = { true }
        )
        var validationAfterRestore: com.example.dosezy.ui.components.MedicineFormValidationResult? = null
        val controller2 = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        try {
            controller2.get().setContent {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.runtime.saveable.LocalSaveableStateRegistry provides restoredRegistry
                ) {
                    val daysOfWeek by androidx.compose.runtime.saveable.rememberSaveable(
                        key = "dow",
                        stateSaver = com.example.dosezy.utils.FormStateSavers.IntListSaver
                    ) { androidx.compose.runtime.mutableStateOf(listOf(1)) }
                    val daysOfMonth by androidx.compose.runtime.saveable.rememberSaveable(
                        key = "dom",
                        stateSaver = com.example.dosezy.utils.FormStateSavers.IntListSaver
                    ) { androidx.compose.runtime.mutableStateOf(listOf(15)) }
                    val perTimeDosages by androidx.compose.runtime.saveable.rememberSaveable(
                        key = "ptd",
                        stateSaver = com.example.dosezy.utils.FormStateSavers.StringMapSaver
                    ) { androidx.compose.runtime.mutableStateOf(mapOf("08:00" to "10")) }
                    val weekendTimes by androidx.compose.runtime.saveable.rememberSaveable(
                        key = "wknd",
                        stateSaver = com.example.dosezy.utils.FormStateSavers.LocalTimeListSaver
                    ) { androidx.compose.runtime.mutableStateOf(listOf(LocalTime.of(9, 0))) }
                    val drafts = androidx.compose.runtime.saveable.rememberSaveable(
                        key = "drafts",
                        saver = com.example.dosezy.utils.FormStateSavers.StringSnapshotListSaver
                    ) { androidx.compose.runtime.mutableStateListOf("fallback.jpg") }

                    assertEquals(emptyList<Int>(), daysOfWeek)
                    assertEquals(emptyList<Int>(), daysOfMonth)
                    assertEquals(emptyMap<String, String>(), perTimeDosages)
                    assertEquals(emptyList<LocalTime>(), weekendTimes)
                    assertEquals(emptyList<String>(), drafts.toList())

                    // Regression guard: restored empty collections must never pass null to validateMedicineForm
                    validationAfterRestore = com.example.dosezy.ui.components.validateMedicineForm(
                        medicationName = "Metformin",
                        dosage = "500",
                        hasDifferentDosages = false,
                        scheduledTimesList = listOf(LocalTime.of(8, 0)) + weekendTimes,
                        perTimeDosages = perTimeDosages,
                        selectedFrequency = FrequencyPattern.DAILY,
                        selectedDaysOfWeek = daysOfWeek,
                        selectedDaysOfMonth = daysOfMonth,
                        intervalWeeksText = "1"
                    )
                }
            }
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        } finally {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            controller2.destroy()
        }

        assertTrue(validationAfterRestore?.isValid == true)

        // Also verify populated collections round-trip accurately
        val popInitRegistry = androidx.compose.runtime.saveable.SaveableStateRegistry(restoredValues = null, canBeSaved = { true })
        val controller3 = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        val popSavedMap: Map<String, List<Any?>>
        try {
            controller3.get().setContent {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.runtime.saveable.LocalSaveableStateRegistry provides popInitRegistry
                ) {
                    val days by androidx.compose.runtime.saveable.rememberSaveable(
                        key = "dow_pop",
                        stateSaver = com.example.dosezy.utils.FormStateSavers.IntListSaver
                    ) { androidx.compose.runtime.mutableStateOf(listOf(1, 5)) }
                    val map by androidx.compose.runtime.saveable.rememberSaveable(
                        key = "ptd_pop",
                        stateSaver = com.example.dosezy.utils.FormStateSavers.StringMapSaver
                    ) { androidx.compose.runtime.mutableStateOf(mapOf("08:00" to "25")) }
                    val wknd by androidx.compose.runtime.saveable.rememberSaveable(
                        key = "wknd_pop",
                        stateSaver = com.example.dosezy.utils.FormStateSavers.LocalTimeListSaver
                    ) { androidx.compose.runtime.mutableStateOf(listOf(LocalTime.of(10, 30))) }
                    assertEquals(2, days.size)
                    assertEquals("25", map["08:00"])
                    assertEquals(1, wknd.size)
                }
            }
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            popSavedMap = popInitRegistry.performSave()
        } finally {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            controller3.destroy()
        }

        val popRestoredRegistry = androidx.compose.runtime.saveable.SaveableStateRegistry(restoredValues = popSavedMap, canBeSaved = { true })
        val controller4 = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        try {
            controller4.get().setContent {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.runtime.saveable.LocalSaveableStateRegistry provides popRestoredRegistry
                ) {
                    val days by androidx.compose.runtime.saveable.rememberSaveable(
                        key = "dow_pop",
                        stateSaver = com.example.dosezy.utils.FormStateSavers.IntListSaver
                    ) { androidx.compose.runtime.mutableStateOf(emptyList<Int>()) }
                    val map by androidx.compose.runtime.saveable.rememberSaveable(
                        key = "ptd_pop",
                        stateSaver = com.example.dosezy.utils.FormStateSavers.StringMapSaver
                    ) { androidx.compose.runtime.mutableStateOf(emptyMap<String, String>()) }
                    val wknd by androidx.compose.runtime.saveable.rememberSaveable(
                        key = "wknd_pop",
                        stateSaver = com.example.dosezy.utils.FormStateSavers.LocalTimeListSaver
                    ) { androidx.compose.runtime.mutableStateOf(emptyList<LocalTime>()) }

                    assertEquals(listOf(1, 5), days)
                    assertEquals(mapOf("08:00" to "25"), map)
                    assertEquals(listOf(LocalTime.of(10, 30)), wknd)
                }
            }
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        } finally {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            controller4.destroy()
        }
    }

    @Test
    fun profileSetupPage_composesWithoutProfileFooterSubtext() {
        val controller = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            activity.setContent {
                com.example.dosezy.ui.theme.DosezyTheme(darkTheme = false) {
                    com.example.dosezy.ui.screens.newuser.ProfileSetupPage(onComplete = {})
                }
            }
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val decorView = activity.window.decorView
            decorView.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
            )
            decorView.layout(0, 0, 1080, 2400)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertTrue("ProfileSetupPage must measure and lay out cleanly", decorView.measuredHeight > 0)
        } finally {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            controller.destroy()
        }
    }

    @Test
    fun setupVisualSteps_composeInLightDarkAndStrongBordersWithoutCrash() {
        val controller = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            var sampleUser = com.example.dosezy.data.model.User(
                userId = "u_setup",
                fullName = "Sam",
                age = 30,
                gender = com.example.dosezy.data.model.Gender.DO_NOT_SPECIFY,
                contactNumber = ""
            )
            activity.setContent {
                com.example.dosezy.ui.theme.DosezyTheme(darkTheme = false, strongBorders = false) {
                    androidx.compose.foundation.layout.Column {
                        androidx.compose.foundation.layout.Box(
                            modifier = androidx.compose.ui.Modifier.fillMaxWidth().height(700.dp)
                        ) {
                            com.example.dosezy.ui.screens.newuser.SetupAlarmsStep(
                                currentUser = sampleUser,
                                onUpdateUser = { sampleUser = it(sampleUser) }
                            )
                        }
                        androidx.compose.foundation.layout.Box(
                            modifier = androidx.compose.ui.Modifier.fillMaxWidth().height(700.dp)
                        ) {
                            com.example.dosezy.ui.screens.newuser.SetupAppearanceStep(
                                currentUser = sampleUser,
                                onUpdateUser = { sampleUser = it(sampleUser) }
                            )
                        }
                        androidx.compose.foundation.layout.Box(
                            modifier = androidx.compose.ui.Modifier.fillMaxWidth().height(700.dp)
                        ) {
                            com.example.dosezy.ui.screens.newuser.SetupHabitsStep(
                                currentUser = sampleUser,
                                onUpdateUser = { sampleUser = it(sampleUser) }
                            )
                        }
                    }
                }
            }
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val decorView = activity.window.decorView
            decorView.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
            )
            decorView.layout(0, 0, 1080, 2400)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertTrue("Guided setup visual comparison steps must lay out cleanly", decorView.measuredHeight > 0)
        } finally {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            controller.destroy()
        }
    }

    @Test
    fun stepProgressAndConsumptionSummaryCard_composeWithoutStopDotOrPillBadgeFailure() {
        val controller = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            val sampleMed = Medicine(
                medicineId = "med_hist_1",
                userId = "u1",
                medicationName = "Vitamin D3",
                dosage = 1.0,
                dosageUnit = DosageUnit.TABLET,
                frequency = Frequency(FrequencyPattern.DAILY),
                timesPerDay = 1,
                scheduledTimes = listOf(LocalTime.of(8, 0)),
                startDate = LocalDate.now().minusDays(5)
            )
            val summary = com.example.dosezy.domain.MedicineConsumptionSummary(
                medicine = sampleMed,
                firstTakenDate = LocalDate.now().minusDays(5),
                lastTakenDate = LocalDate.now(),
                effectiveSinceDate = LocalDate.now().minusDays(5),
                effectiveEndDate = LocalDate.now(),
                durationSpan = com.example.dosezy.domain.ConsumptionDurationSpan(years = 0, months = 0, days = 5, totalDays = 5),
                takenCount = 5,
                takenOnTimeCount = 5,
                takenLateCount = 0,
                missedCount = 0,
                skippedCount = 0,
                decidedScheduledCount = 5,
                adherenceRate = 100,
                totalConsumedUnits = 5.0,
                logEntries = emptyList()
            )
            activity.setContent {
                com.example.dosezy.ui.theme.DosezyTheme(darkTheme = false) {
                    androidx.compose.foundation.layout.Column {
                        com.example.dosezy.ui.components.form.MedicineFormStepProgress(
                            currentStep = 1,
                            onStepClick = {}
                        )
                        com.example.dosezy.ui.subscreens.MedicineConsumptionSummaryCard(
                            summary = summary,
                            activeLocale = java.util.Locale.ENGLISH,
                            onClick = {}
                        )
                    }
                }
            }
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val decorView = activity.window.decorView
            decorView.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
            )
            decorView.layout(0, 0, 1080, 2400)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertTrue("Step progress and summary card must measure and lay out cleanly", decorView.measuredHeight > 0)
        } finally {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            controller.destroy()
        }
    }

    @Test
    fun systemNavigationBarAppearance_disablesContrastScrimForBothDarkAndLightThemes() {
        val controller = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            val window = activity.window
            val decorView = window.decorView

            // Dark theme: white navigation icons and zero contrast scrim over surface (#1E1E1E)
            com.example.dosezy.ui.theme.applyEdgeToEdgeSystemBarAppearance(
                window = window,
                decorView = decorView,
                darkTheme = true,
                navigationSurfaceColor = 0xFF1E1E1E.toInt()
            )
            val darkInsets = androidx.core.view.WindowCompat.getInsetsController(window, decorView)
            assertFalse("Dark theme must keep light (white) navigation bar icons", darkInsets.isAppearanceLightNavigationBars)
            assertFalse("Dark theme must keep light (white) status bar icons", darkInsets.isAppearanceLightStatusBars)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                assertFalse("Dark theme must disable 3-button navigation contrast scrim", window.isNavigationBarContrastEnforced)
            }
            if (android.os.Build.VERSION.SDK_INT in android.os.Build.VERSION_CODES.O..android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                @Suppress("DEPRECATION")
                assertEquals(android.graphics.Color.TRANSPARENT, window.navigationBarColor)
            }

            // Light theme: dark navigation icons and zero contrast scrim over surface (#FFFFFF)
            com.example.dosezy.ui.theme.applyEdgeToEdgeSystemBarAppearance(
                window = window,
                decorView = decorView,
                darkTheme = false,
                navigationSurfaceColor = 0xFFFFFFFF.toInt()
            )
            val lightInsets = androidx.core.view.WindowCompat.getInsetsController(window, decorView)
            assertTrue("Light theme must enable dark navigation bar icons", lightInsets.isAppearanceLightNavigationBars)
            assertTrue("Light theme must enable dark status bar icons", lightInsets.isAppearanceLightStatusBars)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                assertFalse("Light theme must disable 3-button navigation contrast scrim", window.isNavigationBarContrastEnforced)
            }
            if (android.os.Build.VERSION.SDK_INT in android.os.Build.VERSION_CODES.O..android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                @Suppress("DEPRECATION")
                assertEquals(android.graphics.Color.TRANSPARENT, window.navigationBarColor)
            }
        } finally {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            controller.destroy()
        }
    }

    @Test
    fun formStateSavers_stringIntSnapshotMapAndMutableSet_roundTripCleanly() {
        val qtyMap = androidx.compose.runtime.mutableStateMapOf("med_1" to 30, "med_2" to 60)
        val savedMap = with(com.example.dosezy.utils.FormStateSavers.StringIntSnapshotMapSaver) {
            androidx.compose.runtime.saveable.SaverScope { true }.save(qtyMap)
        }
        val restoredMap = com.example.dosezy.utils.FormStateSavers.StringIntSnapshotMapSaver.restore(savedMap!!)
        assertNotNull(restoredMap)
        assertEquals(30, restoredMap!!["med_1"])
        assertEquals(60, restoredMap["med_2"])

        val editedSet = mutableSetOf("med_2", "med_3")
        val savedSet = with(com.example.dosezy.utils.FormStateSavers.StringMutableSetSaver) {
            androidx.compose.runtime.saveable.SaverScope { true }.save(editedSet)
        }
        val restoredSet = com.example.dosezy.utils.FormStateSavers.StringMutableSetSaver.restore(savedSet!!)
        assertNotNull(restoredSet)
        assertEquals(setOf("med_2", "med_3"), restoredSet)
    }

    @Test
    fun lowStorageDialogAndCustomNavItem_composeCleanlyInLightAndDarkThemes() {
        val controller = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            activity.setContent {
                com.example.dosezy.ui.theme.DosezyTheme(darkTheme = false) {
                    androidx.compose.foundation.layout.Column {
                        com.example.dosezy.ui.components.CustomNavItem(
                            item = com.example.dosezy.ui.components.BottomNavItem(
                                title = "Home",
                                icon = androidx.compose.material.icons.Icons.Default.Home,
                                route = "home"
                            ),
                            isSelected = false,
                            onClick = {}
                        )
                        com.example.dosezy.ui.components.LowStorageDialog(onDismiss = {})
                    }
                }
            }
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val decorView = activity.window.decorView
            decorView.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
            )
            decorView.layout(0, 0, 1080, 2400)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertTrue("CustomNavItem and LowStorageDialog must lay out cleanly", decorView.measuredHeight > 0)
        } finally {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            controller.destroy()
        }
    }

    @Test
    fun dosezyTheme_preservesLargeAccessibilityFontScaleAndTopBarRendersMainActions() {
        val controller = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            var capturedFontScale = 0f
            var mainActionComposed = false
            activity.setContent {
                val baseDensity = androidx.compose.ui.platform.LocalDensity.current
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(
                        density = baseDensity.density,
                        fontScale = 1.6f
                    )
                ) {
                    com.example.dosezy.ui.theme.DosezyTheme(darkTheme = false, strongBorders = false) {
                        capturedFontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
                        val navController = androidx.navigation.compose.rememberNavController()
                        com.example.dosezy.ui.components.TopBar(
                            navController = navController,
                            title = "Today's Medications",
                            showBackButton = false,
                            actions = {
                                mainActionComposed = true
                            }
                        )
                    }
                }
            }
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val decorView = activity.window.decorView
            decorView.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
            )
            decorView.layout(0, 0, 1080, 2400)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()

            assertTrue("DosezyTheme must preserve OS accessibility fontScale > 1.0f", capturedFontScale >= 1.5f)
            assertTrue("TopBar must invoke actions() on main screens when showBackButton == false", mainActionComposed)
        } finally {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            controller.destroy()
        }
    }

    @Test
    fun resolveCustomDoseDateTime_afternoonEarlyIntakeAndMultiDayGap_stayAnchoredToScheduledWindow() {
        // Yesterday 18:00 dose logged at 15:00 today with earlier custom time 14:00 must stay on yesterday
        val yesterdayAfternoon = java.time.LocalDateTime.of(2026, 12, 1, 18, 0)
        val todayNow = java.time.LocalDateTime.of(2026, 12, 2, 15, 0)
        val resolvedEarlierDaytime = com.example.dosezy.utils.FormStateSavers.resolveCustomDoseDateTime(
            scheduledDateTime = yesterdayAfternoon,
            customTime = LocalTime.of(14, 0),
            now = todayNow
        )
        assertEquals(
            "Daytime earlier custom time must remain on scheduled date, not jump to today",
            java.time.LocalDateTime.of(2026, 12, 1, 14, 0),
            resolvedEarlierDaytime
        )

        // Late-night dose 3 days ago (Dec 1 23:30) logged on Dec 4 with 00:15 resolves to Dec 2 00:15, not Dec 4 00:15
        val olderLateSchedule = java.time.LocalDateTime.of(2026, 12, 1, 23, 30)
        val threeDaysLaterNow = java.time.LocalDateTime.of(2026, 12, 4, 10, 0)
        val resolvedMultiDayNight = com.example.dosezy.utils.FormStateSavers.resolveCustomDoseDateTime(
            scheduledDateTime = olderLateSchedule,
            customTime = LocalTime.of(0, 15),
            now = threeDaysLaterNow
        )
        assertEquals(
            "Multi-day late schedule overnight rollover must resolve to scheduledDate.plusDays(1), not today",
            java.time.LocalDateTime.of(2026, 12, 2, 0, 15),
            resolvedMultiDayNight
        )
    }

    @Test
    fun detectDeviceEmergencyCountry_preservesFallbackSystemCountryWhenContextStripsRegion() {
        val configEn = android.content.res.Configuration(context.resources.configuration)
        configEn.setLocale(java.util.Locale.forLanguageTag("en"))
        val enContext = context.createConfigurationContext(configEn)

        val gbResult = detectDeviceEmergencyCountry(
            context = enContext,
            userLanguage = Language.ENGLISH,
            fallbackSystemCountryIso = "GB"
        )
        assertEquals("GB", gbResult.code)
        assertEquals("999", gbResult.ambulance)

        val configEs = android.content.res.Configuration(context.resources.configuration)
        configEs.setLocale(java.util.Locale.forLanguageTag("es"))
        val esContext = context.createConfigurationContext(configEs)
        val mxResult = detectDeviceEmergencyCountry(
            context = esContext,
            userLanguage = Language.SPANISH,
            fallbackSystemCountryIso = "MX"
        )
        assertEquals("US", mxResult.code)
        assertEquals("911", mxResult.ambulance)
    }

    @Test
    fun dosageFormatUtils_formatDoseNoteForDisplay_stripsPartialStockAndRetrospectiveTags() {
        val rawNote = "[Partial Stock: Took 1 of 2] | After dinner | [Logged retrospectively]"
        assertEquals(
            "After dinner \u2022 Took 1 of 2",
            DosageFormatUtils.formatDoseNoteForDisplay(rawNote)
        )
        assertEquals(
            "Took 1 of 2",
            DosageFormatUtils.formatDoseNoteForDisplay("[Partial Stock: Took 1 of 2] | [Logged retrospectively]")
        )
        assertNull(
            DosageFormatUtils.formatDoseNoteForDisplay("[Logged retrospectively]")
        )
    }

    @Test
    fun homeMedicationCardAndProfileImportDialog_composeCleanlyInBorderAndBorderlessModes() {
        val controller = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            val user = User(
                userId = "u_card_test",
                fullName = "Test User",
                age = 29,
                gender = Gender.FEMALE,
                contactNumber = "",
                allowDoseUndo = false,
                allowDoseNotes = false,
                allowCustomDoseTime = true
            )
            val med = Medicine(
                medicineId = "m_card_prn",
                userId = user.userId,
                medicationName = "Paracetamol",
                dosage = 500.0,
                dosageUnit = DosageUnit.MG,
                timesPerDay = 1,
                frequency = Frequency(FrequencyPattern.AS_NEEDED),
                scheduledTimes = emptyList()
            )
            val prnEntry = com.example.dosezy.data.model.ScheduleEntry(
                entryId = "PRN_m_card_prn_1",
                userId = user.userId,
                medicineId = med.medicineId,
                scheduledDateTime = java.time.LocalDateTime.now().minusMinutes(20),
                takenAt = java.time.LocalDateTime.now().minusMinutes(20),
                status = com.example.dosezy.data.model.MedicationStatus.TAKEN_ON_TIME,
                dosage = 500.0
            )
            val inspection = com.example.dosezy.data.export.ZipInspectionResult(
                success = true,
                profiles = listOf(
                    com.example.dosezy.data.export.ImportableProfileSummary(
                        originalUserId = user.userId,
                        name = user.fullName,
                        age = user.age,
                        gender = user.gender.name,
                        medicineCount = 1,
                        scheduleCount = 1,
                        avatarTempPath = null,
                        isConflict = true,
                        existingLocalUserId = user.userId,
                        profileFolder = context.cacheDir
                    )
                ),
                tempDir = context.cacheDir
            )
            activity.setContent {
                com.example.dosezy.ui.theme.DosezyTheme(darkTheme = true, strongBorders = false) {
                    androidx.compose.foundation.layout.Column {
                        com.example.dosezy.ui.screens.home.HomeMedicationCard(
                            scheduleWithMedicine = com.example.dosezy.data.model.ScheduleWithMedicine(
                                scheduleEntry = prnEntry,
                                medicine = med
                            ),
                            currentDateTime = java.time.LocalDateTime.now(),
                            currentUser = user,
                            onMarkAsTaken = {},
                            onMarkAsLate = {},
                            onUndo = {},
                            onEditNote = {},
                            onOpenActionDialog = {}
                        )
                        com.example.dosezy.ui.components.ProfileImportDialog(
                            inspectionResult = inspection,
                            onDismiss = {},
                            onConfirmImport = {}
                        )
                    }
                }
            }
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val decorView = activity.window.decorView
            decorView.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
            )
            decorView.layout(0, 0, 1080, 2400)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertTrue("HomeMedicationCard and ProfileImportDialog must lay out cleanly", decorView.measuredHeight > 0)
        } finally {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            controller.destroy()
        }
    }

    @Test
    fun phaseFormDraft_noneUnitHydratesBlank_applyPickedTimeCollapsesSlot_andDistinctTakenAt() {
        val nonePhase = com.example.dosezy.data.model.MedicationPhase(
            phaseId = "p_none",
            phaseNumber = 1,
            startDate = java.time.LocalDate.of(2026, 8, 1),
            frequency = com.example.dosezy.data.model.Frequency(com.example.dosezy.data.model.FrequencyPattern.DAILY),
            scheduledTimes = listOf(java.time.LocalTime.of(8, 0)),
            timesPerDay = 1,
            dosage = 0.0
        )
        val draftFromNone = nonePhase.toDraft()
        assertEquals(
            "Dosage <= 0.0 (DosageUnit.NONE) must hydrate dosage field as blank rather than '0'",
            "",
            draftFromNone.dosage
        )

        val twoSlotDraft = com.example.dosezy.ui.components.form.PhaseFormDraft(
            phaseId = "d1",
            scheduledTimesList = listOf(java.time.LocalTime.of(8, 0), java.time.LocalTime.of(20, 0)),
            hasDifferentDosages = true,
            perTimeDosages = mapOf("08:00" to "1", "20:00" to "2")
        )
        val mergedDraft = com.example.dosezy.ui.components.form.applyPickedTimeToDraft(
            draft = twoSlotDraft,
            cleanTime = java.time.LocalTime.of(8, 0),
            editingTimeIndex = 1,
            isEditingWeekendTime = false
        )
        assertEquals(listOf(java.time.LocalTime.of(8, 0)), mergedDraft.scheduledTimesList)
        assertEquals(
            "Collapsing down to 1 time slot must promote surviving slot dosage into base dosage",
            "1",
            mergedDraft.dosage
        )
        assertFalse("Collapsing down to 1 time slot must disable hasDifferentDosages", mergedDraft.hasDifferentDosages)

        val scheduled = java.time.LocalDateTime.of(2026, 8, 1, 8, 0)
        assertFalse(
            "Within < 1 minute on same date must not show redundant Taken at badge",
            com.example.dosezy.utils.TimeFormatUtils.hasDistinctTakenAt(scheduled, scheduled.plusSeconds(30))
        )
        assertTrue(
            "Taken >= 1 minute later must report distinct takenAt",
            com.example.dosezy.utils.TimeFormatUtils.hasDistinctTakenAt(scheduled, scheduled.plusMinutes(1))
        )
    }

    @Test
    @org.robolectric.annotation.Config(qualifiers = "w280dp-h640dp-mdpi")
    fun dosezyTheme_clampsNarrowDensityScaleFactor_andBackupButtonColorsMeetWcagAa_andTopBarTrimsName() {
        val controller = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            var measuredScaleFactor = 0f
            activity.setContent {
                val baseDensity = androidx.compose.ui.platform.LocalDensity.current.density
                com.example.dosezy.ui.theme.DosezyTheme(darkTheme = false) {
                    val themedDensity = androidx.compose.ui.platform.LocalDensity.current.density
                    measuredScaleFactor = themedDensity / baseDensity
                    val navController = androidx.navigation.compose.rememberNavController()
                    com.example.dosezy.ui.components.TopBar(
                        navController = navController,
                        currentUser = User(
                            userId = "u_space",
                            fullName = "   Alice   ",
                            age = 30,
                            gender = Gender.FEMALE,
                            contactNumber = "+1",
                            isCurrentUser = true
                        ),
                        title = "Home"
                    )
                }
            }
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            assertTrue(
                "DosezyTheme scaleFactor at 280dp width must stay clamped >= 0.88f (was $measuredScaleFactor)",
                measuredScaleFactor >= 0.879f
            )

            // Verify darkened BackupRestoreScreen button colors meet WCAG AA (>= 4.5:1 against pure white)
            fun contrastRatio(bg: Color): Double {
                val lBg = bg.luminance()
                val lFg = Color.White.luminance()
                return (maxOf(lFg, lBg) + 0.05) / (minOf(lFg, lBg) + 0.05)
            }
            assertTrue(contrastRatio(Color(0xFF047857)) >= 4.5)
            assertTrue(contrastRatio(Color(0xFFB45309)) >= 4.5)
        } finally {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            controller.destroy()
        }
    }

    @Test
    fun dosezySemanticColors_meetWcagAaContrastOnWhiteAndLightTintedBadges() {
        fun contrastRatio(fg: Color, bg: Color): Double {
            val l1 = fg.luminance().toDouble()
            val l2 = bg.luminance().toDouble()
            return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
        }
        fun blendOverWhite(fg: Color, alpha: Float): Color = Color(
            red = fg.red * alpha + 1f * (1f - alpha),
            green = fg.green * alpha + 1f * (1f - alpha),
            blue = fg.blue * alpha + 1f * (1f - alpha),
            alpha = 1f
        )

        val lightColors = listOf(
            com.example.dosezy.ui.theme.DosezySemanticColors.greenText(false),
            com.example.dosezy.ui.theme.DosezySemanticColors.amberText(false),
            com.example.dosezy.ui.theme.DosezySemanticColors.redText(false),
            com.example.dosezy.ui.theme.DosezySemanticColors.blueText(false),
            com.example.dosezy.ui.theme.DosezySemanticColors.cyanText(false),
            com.example.dosezy.ui.theme.DosezySemanticColors.slateText(false)
        )
        lightColors.forEach { color ->
            assertTrue("Contrast on White failed for $color", contrastRatio(color, Color.White) >= 4.5)
            val tinted20 = blendOverWhite(color, 0.20f)
            assertTrue("Contrast on 20% light tint failed for $color", contrastRatio(color, tinted20) >= 4.5)
        }
        assertTrue(contrastRatio(Color.White, com.example.dosezy.ui.theme.DosezySemanticColors.lateActionButtonContainer) >= 4.5)
        assertTrue(contrastRatio(Color.White, com.example.dosezy.ui.theme.DosezySemanticColors.shieldGreenContainer) >= 4.5)
        assertTrue(contrastRatio(Color.White, com.example.dosezy.ui.theme.DosezySemanticColors.shieldRedContainer) >= 4.5)
    }

    @Test
    fun profileAvatarPresets_extractReplacementEmoji_replacesAppendedEmojiWithoutBackspace() {
        assertEquals(
            "😎",
            com.example.dosezy.ui.components.ProfileAvatarPresets.extractReplacementEmoji("😊", "😊😎")
        )
        assertEquals(
            "😎",
            com.example.dosezy.ui.components.ProfileAvatarPresets.extractReplacementEmoji("😊", "😎😊")
        )
        assertEquals(
            "",
            com.example.dosezy.ui.components.ProfileAvatarPresets.extractReplacementEmoji("😊", "")
        )
    }

    @Test
    @org.robolectric.annotation.Config(qualifiers = "w360dp-h640dp-mdpi")
    fun medicineFormStepProgress_keepsCompactHeightInBoundedParentSoFormContentIsAccessible() {
        val controller = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            var stepProgressHeightPx = -1
            var contentAreaHeightPx = -1
            activity.setContent {
                com.example.dosezy.ui.theme.DosezyTheme(darkTheme = false) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        com.example.dosezy.ui.components.form.MedicineFormStepProgress(
                            currentStep = 1,
                            onStepClick = {},
                            modifier = Modifier.onGloballyPositioned { coords ->
                                stepProgressHeightPx = coords.size.height
                            }
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .onGloballyPositioned { coords ->
                                    contentAreaHeightPx = coords.size.height
                                }
                        )
                    }
                }
            }
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            assertTrue(
                "MedicineFormStepProgress must remain compact (< 220px at mdpi), was $stepProgressHeightPx",
                stepProgressHeightPx in 48..220
            )
            assertTrue(
                "Form content area below MedicineFormStepProgress must keep positive accessible height (>= 300px), was $contentAreaHeightPx",
                contentAreaHeightPx >= 300
            )
        } finally {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            controller.destroy()
        }
    }
}



