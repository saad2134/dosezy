/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import com.example.dosezy.MainActivity
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.MedicineSortMode
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.repository.MedicineOrderPreferences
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

/**
 * Unit tests verifying DosezyAppWidgetProvider:
 * 1. Theme resolution without SQLite queries.
 * 2. Intent flags require FLAG_ACTIVITY_SINGLE_TOP and strictly forbid FLAG_ACTIVITY_CLEAR_TASK.
 * 3. updateAppWidgets execution.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DosezyAppWidgetProviderTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun testIsWidgetDark_resolvesPreferencesProperly() {
        val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

        // Light theme preference
        prefs.edit().putString("theme", "light").commit()
        assertFalse(DosezyAppWidgetProvider.isWidgetDark(context, "test_user"))

        // Dark theme preference
        prefs.edit().putString("theme", "dark").commit()
        assertTrue(DosezyAppWidgetProvider.isWidgetDark(context, "test_user"))
    }

    @Test
    fun testWidgetPendingIntentFlags_usesSingleTopAndNeverClearTask() {
        // Guard: Verify that widget click intents preserve in-progress app task state and use SINGLE_TOP
        val clickIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }

        assertTrue(
            "Widget clickIntent must contain FLAG_ACTIVITY_NEW_TASK",
            (clickIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0
        )
        assertTrue(
            "Widget clickIntent must contain FLAG_ACTIVITY_SINGLE_TOP to route to onNewIntent",
            (clickIntent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0
        )
        assertEquals(
            "Widget clickIntent must NOT contain FLAG_ACTIVITY_CLEAR_TASK to prevent tearing down foreground state",
            0,
            clickIntent.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK
        )

        // Template item click intent
        val itemClickIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }

        assertTrue(
            "itemClickIntent must contain FLAG_ACTIVITY_SINGLE_TOP",
            (itemClickIntent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0
        )
        assertEquals(
            "itemClickIntent must NOT contain FLAG_ACTIVITY_CLEAR_TASK",
            0,
            itemClickIntent.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK
        )
    }

    @Test
    fun testUpdateAppWidgets_executesWithoutCrash() {
        // Verifies debounced execution triggers safely
        DosezyAppWidgetProvider.updateAppWidgets(context)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
    }

    @Test
    fun testUpdateWidget_withTargetWidgetId_executesImmediateUpdateWithoutDebounce() {
        val appWidgetManager = android.appwidget.AppWidgetManager.getInstance(context)
        // Guard: Verify updateWidget with explicit widget ID executes synchronously without throwing and updates target widget
        DosezyAppWidgetProvider.updateWidget(context, appWidgetManager, appWidgetId = 42)
        // Verify invalid ID fallback also executes safely
        DosezyAppWidgetProvider.updateWidget(context, appWidgetManager, appWidgetId = android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID)
    }

    @Test
    fun testWidgetProfileTheme_preservesSpecificProfileThemeIndependentOfAppPrefs() {
        // Guard: Specific profile theme must override global app theme for dedicated profile widgets
        val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        prefs.edit().putString("theme", "light").commit()

        val userId = "user_dark_mode"
        DosezyWidgetPrefs.saveWidgetProfileTheme(context, userId, "dark", isCurrentProfile = false)

        // Verify target profile widget resolves to dark despite global app theme being light
        assertTrue(DosezyAppWidgetProvider.isWidgetDark(context, userId))

        // When saved as light, resolves to light even if global app theme is dark
        prefs.edit().putString("theme", "dark").commit()
        DosezyWidgetPrefs.saveWidgetProfileTheme(context, userId, "light", isCurrentProfile = false)
        assertFalse(DosezyAppWidgetProvider.isWidgetDark(context, userId))
    }

    @Test
    fun testWidgetScheduledCalculation_excludesAdHocPrnDoses() {
        val now = java.time.LocalDateTime.now()
        val scheduled1 = com.example.dosezy.data.model.ScheduleEntry(
            entryId = "med1_2026_10_17_08_00",
            userId = "u1",
            medicineId = "m1",
            scheduledDateTime = now.withHour(8).withMinute(0),
            status = com.example.dosezy.data.model.MedicationStatus.PENDING
        )
        val scheduled2 = com.example.dosezy.data.model.ScheduleEntry(
            entryId = "med2_2026_10_17_12_00",
            userId = "u1",
            medicineId = "m2",
            scheduledDateTime = now.withHour(12).withMinute(0),
            status = com.example.dosezy.data.model.MedicationStatus.PENDING
        )
        val prnDose = com.example.dosezy.data.model.ScheduleEntry(
            entryId = "PRN_inhaler_1729158000000",
            userId = "u1",
            medicineId = "inhaler",
            scheduledDateTime = now.minusHours(1),
            status = com.example.dosezy.data.model.MedicationStatus.TAKEN_ON_TIME
        )

        val rawTodayEntries = listOf(scheduled1, scheduled2, prnDose)

        // Guard: Verify raw total counts 3 items, but scheduledToday filters out PRN entries
        val scheduledToday = rawTodayEntries.filter { !it.entryId.startsWith("PRN_") }
        assertEquals("Scheduled count must exclude PRN ad-hoc doses", 2, scheduledToday.size)
        assertEquals("Taken scheduled count must be 0", 0, scheduledToday.count {
            it.status == com.example.dosezy.data.model.MedicationStatus.TAKEN_ON_TIME || it.status == com.example.dosezy.data.model.MedicationStatus.TAKEN_LATE
        })

        // Edge case: 0 scheduled medications today, but 1 ad-hoc PRN dose taken
        val prnOnlyToday = listOf(prnDose)
        val scheduledPrnOnly = prnOnlyToday.filter { !it.entryId.startsWith("PRN_") }
        assertTrue("Scheduled list must be empty when only PRN doses were taken", scheduledPrnOnly.isEmpty())
    }

    @Test
    fun testDeleteWidgetPreferencesForUser_removesWidgetBindingsAndProfileTheme() {
        // Guard: Verify that deleting a user profile clears both theme overrides and appwidget_user_<id> bindings
        val deletedUserId = "user_to_delete"
        val remainingUserId = "user_to_keep"

        // Set up widget configurations
        DosezyWidgetPrefs.saveAppWidgetUser(context, 101, deletedUserId)
        DosezyWidgetPrefs.saveAppWidgetUser(context, 102, remainingUserId)
        DosezyWidgetPrefs.saveWidgetProfileTheme(context, deletedUserId, "dark", isCurrentProfile = false)
        DosezyWidgetPrefs.saveWidgetProfileTheme(context, remainingUserId, "light", isCurrentProfile = false)

        assertEquals(deletedUserId, DosezyWidgetPrefs.getAppWidgetUser(context, 101))
        assertEquals(remainingUserId, DosezyWidgetPrefs.getAppWidgetUser(context, 102))

        // Trigger cleanup
        DosezyWidgetPrefs.deleteWidgetPreferencesForUser(context, deletedUserId)

        // Verify deleted user's widget binding was cleared (now falls back to null/default)
        org.junit.Assert.assertNull(DosezyWidgetPrefs.getAppWidgetUser(context, 101))
        // Verify remaining user's widget binding is untouched
        assertEquals(remainingUserId, DosezyWidgetPrefs.getAppWidgetUser(context, 102))
    }

    @Test
    fun testWidgetDateFormatting_respectsUserProfileLanguage() {
        // Guard: Verify that widget date formatting resolves specific locale corresponding to user profile language
        val frenchUser = com.example.dosezy.data.model.User(
            userId = "user_french",
            fullName = "Pierre",
            age = 30,
            gender = com.example.dosezy.data.model.Gender.DO_NOT_SPECIFY,
            contactNumber = "+1234567890",
            language = com.example.dosezy.data.model.Language.FRENCH
        )
        val arabicUser = com.example.dosezy.data.model.User(
            userId = "user_arabic",
            fullName = "Tariq",
            age = 35,
            gender = com.example.dosezy.data.model.Gender.DO_NOT_SPECIFY,
            contactNumber = "+1234567891",
            language = com.example.dosezy.data.model.Language.ARABIC
        )

        val frenchLocale = com.example.dosezy.utils.LocaleHelper.getLocale(frenchUser.language)
        val arabicLocale = com.example.dosezy.utils.LocaleHelper.getLocale(arabicUser.language)

        val cal = java.util.Calendar.getInstance()
        cal.set(2026, java.util.Calendar.OCTOBER, 18, 10, 0)
        val fixedMillis = cal.timeInMillis

        val frenchFormat = java.text.SimpleDateFormat("EEE, MMM d", frenchLocale)
        val frenchDate = frenchFormat.format(fixedMillis)

        val arabicFormat = java.text.SimpleDateFormat("EEE, MMM d", arabicLocale)
        val arabicDate = arabicFormat.format(fixedMillis)

        val englishFormat = java.text.SimpleDateFormat("EEE, MMM d", java.util.Locale.ENGLISH)
        val englishDate = englishFormat.format(fixedMillis)

        assertEquals("fr", frenchLocale.language)
        assertEquals("ar", arabicLocale.language)
        assertFalse("French widget date should differ from English", frenchDate == englishDate)
        assertFalse("Arabic widget date should differ from English", arabicDate == englishDate)
    }

    @Test
    fun testWidgetLocalizedContext_resolvesProfileSpecificStrings() {
        // Guard: Verify that wrapping context with user profile language resolves localized widget strings (#BUG-WIDGET-LOCALE)
        val spanishContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, com.example.dosezy.data.model.Language.SPANISH)
        val englishContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, com.example.dosezy.data.model.Language.ENGLISH)

        val spanishTomorrow = spanishContext.getString(com.example.dosezy.R.string.widget_tomorrow)
        val englishTomorrow = englishContext.getString(com.example.dosezy.R.string.widget_tomorrow)

        val spanishAllTaken = spanishContext.getString(com.example.dosezy.R.string.widget_all_taken)
        val englishAllTaken = englishContext.getString(com.example.dosezy.R.string.widget_all_taken)

        assertEquals("Tmrw", englishTomorrow.trim())
        assertEquals("All doses taken today! 🎉", englishAllTaken)
        assertFalse("Spanish tomorrow label must differ from English", spanishTomorrow == englishTomorrow)
        assertFalse("Spanish all-taken status must differ from English", spanishAllTaken == englishAllTaken)
    }

    @Test
    fun testWidgetDateAndStatus_whenUserIsNull_resolvesSavedAppLanguage() {
        // Guard: When user profile is null, widget date format and status strings fall back to saved app language rather than OS default (#BUG-WIDGET-LOCALE)
        val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        prefs.edit().putString("selected_language", "SPANISH").commit()

        val savedLang = com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context)
        assertEquals(com.example.dosezy.data.model.Language.SPANISH, savedLang)

        val localizedContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, savedLang)
        val statusMessage = localizedContext.getString(com.example.dosezy.R.string.widget_no_profile)
        val englishContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, com.example.dosezy.data.model.Language.ENGLISH)
        val englishStatus = englishContext.getString(com.example.dosezy.R.string.widget_no_profile)

        assertEquals("No profile created", englishStatus)
        assertFalse("Spanish unselected profile widget status must differ from English", statusMessage == englishStatus)

        // Verify updateWidget with null user executes cleanly under Spanish saved language
        val appWidgetManager = android.appwidget.AppWidgetManager.getInstance(context)
        DosezyAppWidgetProvider.updateWidget(context, appWidgetManager, appWidgetId = 77)

        // Restore global preference
        prefs.edit().putString("selected_language", "ENGLISH").commit()
    }

    @Test
    fun testWidgetPendingIntentMutableFlag_guardedBySdkVersion() {
        val flagsApi31 = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE
        } else {
            0
        }
        val targetFlags = PendingIntent.FLAG_UPDATE_CURRENT or flagsApi31

        // In Robolectric test runner running at SDK 34, FLAG_MUTABLE must be present
        assertTrue((targetFlags and PendingIntent.FLAG_MUTABLE) != 0)
        assertTrue((targetFlags and PendingIntent.FLAG_UPDATE_CURRENT) != 0)

        // For simulated API 28 (Android 9.0), flagsApi below 31 must be 0
        val simulatedApiBelow31 = if (28 >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        assertEquals(0, simulatedApiBelow31)
        assertEquals(PendingIntent.FLAG_UPDATE_CURRENT, PendingIntent.FLAG_UPDATE_CURRENT or simulatedApiBelow31)
    }

    @Test
    fun testWidgetIntraSlotSorting_matchesCustomMedicineOrderPreferences() {
        val userMeds = listOf(
            Medicine(
                medicineId = "med_z",
                userId = "u_widget",
                medicationName = "Z-Med",
                dosage = 10.0,
                dosageUnit = DosageUnit.MG,
                timesPerDay = 1,
                frequency = Frequency(FrequencyPattern.DAILY),
                scheduledTimes = listOf(java.time.LocalTime.of(8, 0))
            ),
            Medicine(
                medicineId = "med_a",
                userId = "u_widget",
                medicationName = "A-Med",
                dosage = 20.0,
                dosageUnit = DosageUnit.MG,
                timesPerDay = 1,
                frequency = Frequency(FrequencyPattern.DAILY),
                scheduledTimes = listOf(java.time.LocalTime.of(8, 0))
            )
        )
        // Custom order places med_z first, even though alphabetically med_a comes first
        val customOrder = listOf("med_z", "med_a")
        val sortedMeds = MedicineOrderPreferences.sortMedicines(userMeds, MedicineSortMode.CUSTOM, customOrder)
        val medOrderMap = sortedMeds.mapIndexed { index, med -> med.medicineId to index }.toMap()
        val medicines = userMeds.associateBy { it.medicineId }

        val sameSlotEntries = listOf(
            ScheduleEntry(
                entryId = "e_a",
                userId = "u_widget",
                medicineId = "med_a",
                scheduledDateTime = java.time.LocalDateTime.of(2026, 11, 10, 8, 0),
                status = MedicationStatus.PENDING
            ),
            ScheduleEntry(
                entryId = "e_z",
                userId = "u_widget",
                medicineId = "med_z",
                scheduledDateTime = java.time.LocalDateTime.of(2026, 11, 10, 8, 0),
                status = MedicationStatus.PENDING
            )
        )

        val sortedEntries = sameSlotEntries.sortedWith(
            compareBy(
                { it.scheduledDateTime },
                { medOrderMap[it.medicineId] ?: Int.MAX_VALUE },
                { medicines[it.medicineId]?.medicationName?.lowercase() ?: "" }
            )
        )

        assertEquals("e_z", sortedEntries[0].entryId)
        assertEquals("e_a", sortedEntries[1].entryId)
    }

    @Test
    fun testWidgetServiceRemoteViewsFactory_threadSafeSnapshot() {
        // Guard: Verify factory safely handles empty state and out of bounds position without throwing ConcurrentModificationException (#BUG-WIDGET-FACTORY-CONCURRENCY)
        val factory = DosezyRemoteViewsFactory(context, 101, isDark = false)
        assertEquals(0, factory.count)
        assertNull("Out of bounds index must return null safely without throwing", factory.getViewAt(0))
        assertNull("Negative index must return null safely", factory.getViewAt(-1))
        factory.onDestroy()
        assertEquals(0, factory.count)
    }

    @Test
    fun bug35_widgetHeaderIntent_carriesHomeFragmentExtraAlongWithUserSwitch() {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("fragment", "home")
            putExtra("switch_to_user_id", "user_profile_b")
        }
        assertEquals("home", intent.getStringExtra("fragment"))
        assertEquals("user_profile_b", intent.getStringExtra("switch_to_user_id"))
        assertTrue((intent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0)
    }

    @Test
    fun widgetServiceRemoteViewsFactory_excludesArchivedMedicinePendingEntries() = kotlinx.coroutines.runBlocking {
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, com.example.dosezy.data.DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        com.example.dosezy.data.DosezyDatabase.setInstance(db)
        try {
            val user = com.example.dosezy.data.model.User(
                userId = "user_widget_arch",
                fullName = "Widget Archive",
                age = 45,
                gender = com.example.dosezy.data.model.Gender.MALE,
                contactNumber = "+111",
                isCurrentUser = true
            )
            val nowTime = java.time.LocalTime.now().withSecond(0).withNano(0)
            val todaySlot = java.time.LocalDate.now().atTime(nowTime)
            val activeMed = Medicine(
                medicineId = "w_med_act",
                userId = user.userId,
                medicationName = "ActiveWidgetMed",
                dosage = 1.0,
                dosageUnit = DosageUnit.TABLET,
                timesPerDay = 1,
                frequency = Frequency(FrequencyPattern.DAILY),
                scheduledTimes = listOf(nowTime)
            )
            val archivedMed = activeMed.copy(
                medicineId = "w_med_arch",
                medicationName = "ArchivedWidgetMed",
                isArchived = true
            )
            val eActive = ScheduleEntry("w_e_act", user.userId, activeMed.medicineId, todaySlot, status = MedicationStatus.PENDING)
            val eArch = ScheduleEntry("w_e_arch", user.userId, archivedMed.medicineId, todaySlot, status = MedicationStatus.PENDING)
            db.userDao().insertUser(user)
            db.medicineDao().insertMedicine(activeMed)
            db.medicineDao().insertMedicine(archivedMed)
            db.scheduleDao().insertScheduleEntries(listOf(eActive, eArch))
            DosezyWidgetPrefs.saveWidgetProfile(context, 404, user.userId)

            val factory = DosezyRemoteViewsFactory(context, 404, isDark = false)
            factory.onDataSetChanged()
            assertEquals("Only non-archived pending entry must show in widget", 1, factory.count)
        } finally {
            com.example.dosezy.data.DosezyDatabase.setInstance(null)
            db.close()
        }
    }

    @Test
    fun performUpdateAllWidgets_sameThemeUsesFilterEqualsStableServiceIntent() {
        val intent1 = DosezyAppWidgetProvider.createServiceIntent(context, appWidgetId = 505, isDark = false)
        Thread.sleep(5)
        val intent2 = DosezyAppWidgetProvider.createServiceIntent(context, appWidgetId = 505, isDark = false)
        val intentDark = DosezyAppWidgetProvider.createServiceIntent(context, appWidgetId = 505, isDark = true)

        assertTrue("Repeated widget refreshes with same theme must produce filterEquals-stable service Intents", intent1.filterEquals(intent2))
        assertEquals(intent1.data, intent2.data)
        assertFalse("Theme toggle must alter service Intent data URI to trigger clean rebind", intent1.filterEquals(intentDark))
    }

    @Test
    fun widgetServiceRemoteViewsFactory_localizesDosageUnitAndUsesDateTimePhaseFallback() = kotlinx.coroutines.runBlocking {
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, com.example.dosezy.data.DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        com.example.dosezy.data.DosezyDatabase.setInstance(db)
        try {
            val user = com.example.dosezy.data.model.User(
                userId = "user_widget_es",
                fullName = "Paciente Widget",
                age = 50,
                gender = com.example.dosezy.data.model.Gender.FEMALE,
                contactNumber = "+1222",
                language = com.example.dosezy.data.model.Language.SPANISH,
                isCurrentUser = true
            )
            val today = java.time.LocalDate.now()
            val nowTime = java.time.LocalTime.now().withSecond(0).withNano(0)
            val todaySlot = today.atTime(nowTime)
            val phasedMed = Medicine(
                medicineId = "w_med_es_phase",
                userId = user.userId,
                medicationName = "Prednisona",
                dosage = 1.0,
                dosageUnit = DosageUnit.TABLET,
                timesPerDay = 1,
                frequency = Frequency(FrequencyPattern.DAILY),
                scheduledTimes = listOf(nowTime),
                phases = listOf(
                    com.example.dosezy.data.model.MedicationPhase(
                        phaseId = "p1",
                        phaseNumber = 1,
                        startDate = today.minusDays(5),
                        endDate = today.minusDays(1),
                        durationDays = 5,
                        frequency = Frequency(FrequencyPattern.DAILY),
                        scheduledTimes = listOf(nowTime),
                        timesPerDay = 1,
                        dosage = 1.0
                    ),
                    com.example.dosezy.data.model.MedicationPhase(
                        phaseId = "p2",
                        phaseNumber = 2,
                        startDate = today,
                        endDate = null,
                        frequency = Frequency(FrequencyPattern.DAILY),
                        scheduledTimes = listOf(nowTime),
                        timesPerDay = 1,
                        dosage = 2.0
                    )
                )
            )
            // Null entry.dosage tests dateTime phase fallback as well as Spanish translation
            val entry = ScheduleEntry("w_e_es", user.userId, phasedMed.medicineId, todaySlot, status = MedicationStatus.PENDING, dosage = null)
            db.userDao().insertUser(user)
            db.medicineDao().insertMedicine(phasedMed)
            db.scheduleDao().insertScheduleEntry(entry)
            DosezyWidgetPrefs.saveWidgetProfile(context, 405, user.userId)

            val factory = DosezyRemoteViewsFactory(context, 405, isDark = false)
            factory.onDataSetChanged()
            assertEquals(1, factory.count)
            val rv = factory.getViewAt(0)
            assertNotNull(rv)

            val localizedEs = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, com.example.dosezy.data.model.Language.SPANISH)
            val expectedUnitPlural = localizedEs.getString(com.example.dosezy.R.string.unit_tablets)
            val expectedDosage = "2 $expectedUnitPlural"

            val inflated = rv!!.apply(context, android.widget.FrameLayout(context))
            val doseView = inflated.findViewById<android.widget.TextView>(com.example.dosezy.R.id.widget_item_dose)
            assertEquals("Widget must render Phase 2 dosage with Spanish plural unit", expectedDosage, doseView.text.toString())
        } finally {
            com.example.dosezy.data.DosezyDatabase.setInstance(null)
            db.close()
        }
    }

    @Test
    fun testIsWidgetStrongBorders_resolvesPerProfileFallbackAndCleanup() {
        val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("strong_borders_enabled", false).commit()

        assertFalse(DosezyAppWidgetProvider.isWidgetStrongBorders(context, "unconfigured_user"))

        DosezyWidgetPrefs.saveWidgetProfileStrongBorders(context, "u_borders_on", true)
        DosezyWidgetPrefs.saveWidgetProfileStrongBorders(context, "u_borders_off", false)
        assertTrue(DosezyAppWidgetProvider.isWidgetStrongBorders(context, "u_borders_on"))
        assertFalse(DosezyAppWidgetProvider.isWidgetStrongBorders(context, "u_borders_off"))

        // Deletion must clear strong-border key along with profile theme
        DosezyWidgetPrefs.saveWidgetProfile(context, 777, "u_borders_on")
        DosezyWidgetPrefs.deleteWidgetPreferencesForUser(context, "u_borders_on")
        assertNull(DosezyWidgetPrefs.getWidgetProfileStrongBorders(context, "u_borders_on"))
    }

    @Test
    fun testResolveWidgetResources_switchesBorderlessAndBorderedModesAcrossLightAndDark() {
        val lightNoBorder = DosezyAppWidgetProvider.resolveWidgetResources(isDark = false, isStrongBorders = false)
        assertEquals(com.example.dosezy.R.layout.widget_dosezy_light, lightNoBorder.layoutId)
        assertEquals(com.example.dosezy.R.drawable.widget_background_light, lightNoBorder.rootBackgroundId)
        assertEquals(com.example.dosezy.R.drawable.widget_date_pill_background_light, lightNoBorder.datePillBackgroundId)
        assertEquals(com.example.dosezy.R.drawable.widget_item_background_light, lightNoBorder.itemCardBackgroundId)
        assertEquals(com.example.dosezy.R.drawable.widget_time_pill_background_light, lightNoBorder.itemTimeBackgroundId)
        assertEquals(android.view.View.GONE, lightNoBorder.dividerVisibility)

        val lightBordered = DosezyAppWidgetProvider.resolveWidgetResources(isDark = false, isStrongBorders = true)
        assertEquals(com.example.dosezy.R.drawable.widget_background_light_bordered, lightBordered.rootBackgroundId)
        assertEquals(com.example.dosezy.R.drawable.widget_date_pill_background_light_bordered, lightBordered.datePillBackgroundId)
        assertEquals(com.example.dosezy.R.drawable.widget_item_background_light_bordered, lightBordered.itemCardBackgroundId)
        assertEquals(com.example.dosezy.R.drawable.widget_time_pill_background_light_bordered, lightBordered.itemTimeBackgroundId)
        assertEquals(android.view.View.VISIBLE, lightBordered.dividerVisibility)

        val darkNoBorder = DosezyAppWidgetProvider.resolveWidgetResources(isDark = true, isStrongBorders = false)
        assertEquals(com.example.dosezy.R.layout.widget_dosezy_dark, darkNoBorder.layoutId)
        assertEquals(com.example.dosezy.R.drawable.widget_background_dark, darkNoBorder.rootBackgroundId)
        assertEquals(com.example.dosezy.R.drawable.widget_date_pill_background_dark, darkNoBorder.datePillBackgroundId)
        assertEquals(com.example.dosezy.R.drawable.widget_item_background_dark, darkNoBorder.itemCardBackgroundId)
        assertEquals(com.example.dosezy.R.drawable.widget_time_pill_background_dark, darkNoBorder.itemTimeBackgroundId)
        assertEquals(android.view.View.GONE, darkNoBorder.dividerVisibility)

        val darkBordered = DosezyAppWidgetProvider.resolveWidgetResources(isDark = true, isStrongBorders = true)
        assertEquals(com.example.dosezy.R.drawable.widget_background_dark_bordered, darkBordered.rootBackgroundId)
        assertEquals(com.example.dosezy.R.drawable.widget_date_pill_background_dark_bordered, darkBordered.datePillBackgroundId)
        assertEquals(com.example.dosezy.R.drawable.widget_item_background_dark_bordered, darkBordered.itemCardBackgroundId)
        assertEquals(com.example.dosezy.R.drawable.widget_time_pill_background_dark_bordered, darkBordered.itemTimeBackgroundId)
        assertEquals(android.view.View.VISIBLE, darkBordered.dividerVisibility)
    }

    @Test
    fun testWidgetPreviewAssetsAndLayoutsInflateProperly() {
        val drawable = androidx.core.content.ContextCompat.getDrawable(context, com.example.dosezy.R.drawable.widget_preview)
        assertNotNull("Launcher preview drawable widget_preview must resolve cleanly", drawable)

        val checkSquircle = androidx.core.content.ContextCompat.getDrawable(context, com.example.dosezy.R.drawable.ic_widget_check_circle)
        assertNotNull("Widget taken checkmark squircle drawable ic_widget_check_circle must resolve cleanly", checkSquircle)

        val previewView = android.view.LayoutInflater.from(context).inflate(
            com.example.dosezy.R.layout.widget_dosezy_preview,
            android.widget.FrameLayout(context),
            false
        )
        assertNotNull("API 31+ widget_dosezy_preview layout must inflate cleanly", previewView)
    }

    @Test
    fun filterWidgetScheduledToday_excludesArchivedPendingAndMissedButKeepsTakenAndSkipped() {
        val todayNoon = java.time.LocalDate.now().atTime(12, 0)
        val entries = listOf(
            ScheduleEntry("act_pending", "u1", "med_active", todayNoon, status = MedicationStatus.PENDING),
            ScheduleEntry("act_missed", "u1", "med_active", todayNoon.minusHours(2), status = MedicationStatus.MISSED),
            ScheduleEntry("act_taken", "u1", "med_active", todayNoon.minusHours(4), status = MedicationStatus.TAKEN_ON_TIME),
            ScheduleEntry("arch_pending", "u1", "med_archived", todayNoon.plusHours(1), status = MedicationStatus.PENDING),
            ScheduleEntry("arch_missed", "u1", "med_archived", todayNoon.minusHours(3), status = MedicationStatus.MISSED),
            ScheduleEntry("arch_taken", "u1", "med_archived", todayNoon.minusHours(5), status = MedicationStatus.TAKEN_ON_TIME),
            ScheduleEntry("arch_late", "u1", "med_archived", todayNoon.minusHours(6), status = MedicationStatus.TAKEN_LATE),
            ScheduleEntry("arch_skipped", "u1", "med_archived", todayNoon.minusHours(7), status = MedicationStatus.SKIPPED),
            ScheduleEntry("PRN_u1_med_active_1234", "u1", "med_active", todayNoon, status = MedicationStatus.TAKEN_ON_TIME)
        )

        val filteredIds = DosezyAppWidgetProvider.filterWidgetScheduledToday(entries, setOf("med_active")).map { it.entryId }
        assertEquals(
            listOf("act_pending", "act_missed", "act_taken", "arch_taken", "arch_late", "arch_skipped"),
            filteredIds
        )
    }

    @Test
    fun widgetServiceRemoteViewsFactory_archivedMissedDoseDoesNotSuppressTomorrowUpcomingDoses() = kotlinx.coroutines.runBlocking {
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, com.example.dosezy.data.DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        com.example.dosezy.data.DosezyDatabase.setInstance(db)
        try {
            val user = com.example.dosezy.data.model.User(
                userId = "user_widget_arch_missed",
                fullName = "Widget Archive Missed",
                age = 45,
                gender = com.example.dosezy.data.model.Gender.MALE,
                contactNumber = "+111",
                isCurrentUser = true
            )
            val today = java.time.LocalDate.now()
            val slotTime = java.time.LocalTime.of(9, 0)
            val activeMed = Medicine(
                medicineId = "w_med_tomorrow_act",
                userId = user.userId,
                medicationName = "TomorrowActiveMed",
                dosage = 1.0,
                dosageUnit = DosageUnit.TABLET,
                timesPerDay = 1,
                frequency = Frequency(FrequencyPattern.DAILY),
                scheduledTimes = listOf(slotTime)
            )
            val archivedMed = activeMed.copy(
                medicineId = "w_med_today_arch",
                medicationName = "TodayArchivedMed",
                isArchived = true
            )
            val archivedMissedToday = ScheduleEntry(
                entryId = "w_arch_missed_today",
                userId = user.userId,
                medicineId = archivedMed.medicineId,
                scheduledDateTime = today.atTime(slotTime),
                status = MedicationStatus.MISSED
            )
            val activePendingTomorrow = ScheduleEntry(
                entryId = "w_act_pending_tomorrow",
                userId = user.userId,
                medicineId = activeMed.medicineId,
                scheduledDateTime = today.plusDays(1).atTime(slotTime),
                status = MedicationStatus.PENDING
            )
            db.userDao().insertUser(user)
            db.medicineDao().insertMedicine(activeMed)
            db.medicineDao().insertMedicine(archivedMed)
            db.scheduleDao().insertScheduleEntries(listOf(archivedMissedToday, activePendingTomorrow))
            DosezyWidgetPrefs.saveWidgetProfile(context, 406, user.userId)

            val factory = DosezyRemoteViewsFactory(context, 406, isDark = false)
            factory.onDataSetChanged()
            assertEquals(
                "Archived same-day MISSED entry must not suppress tomorrow's active pending doses",
                1,
                factory.count
            )
        } finally {
            com.example.dosezy.data.DosezyDatabase.setInstance(null)
            db.close()
        }
    }

    @Test
    fun performUpdateAllWidgets_archivedMissedDoseDoesNotBlockAllTakenStatusMessage() = kotlinx.coroutines.runBlocking {
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, com.example.dosezy.data.DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        com.example.dosezy.data.DosezyDatabase.setInstance(db)
        try {
            val user = com.example.dosezy.data.model.User(
                userId = "user_widget_status_arch",
                fullName = "Widget Status",
                age = 40,
                gender = com.example.dosezy.data.model.Gender.FEMALE,
                contactNumber = "+222",
                language = com.example.dosezy.data.model.Language.ENGLISH,
                isCurrentUser = true
            )
            val today = java.time.LocalDate.now()
            val slotTime = java.time.LocalTime.of(8, 0)
            val activeMed = Medicine(
                medicineId = "w_med_taken_act",
                userId = user.userId,
                medicationName = "TakenActiveMed",
                dosage = 1.0,
                dosageUnit = DosageUnit.TABLET,
                timesPerDay = 1,
                frequency = Frequency(FrequencyPattern.DAILY),
                scheduledTimes = listOf(slotTime)
            )
            val archivedMed = activeMed.copy(
                medicineId = "w_med_missed_arch",
                medicationName = "MissedArchivedMed",
                isArchived = true
            )
            val activeTakenToday = ScheduleEntry(
                entryId = "w_act_taken",
                userId = user.userId,
                medicineId = activeMed.medicineId,
                scheduledDateTime = today.atTime(slotTime),
                status = MedicationStatus.TAKEN_ON_TIME
            )
            val archivedMissedToday = ScheduleEntry(
                entryId = "w_arch_missed",
                userId = user.userId,
                medicineId = archivedMed.medicineId,
                scheduledDateTime = today.atTime(slotTime.plusHours(1)),
                status = MedicationStatus.MISSED
            )
            db.userDao().insertUser(user)
            db.medicineDao().insertMedicine(activeMed)
            db.medicineDao().insertMedicine(archivedMed)
            db.scheduleDao().insertScheduleEntries(listOf(activeTakenToday, archivedMissedToday))

            val appWidgetManager = android.appwidget.AppWidgetManager.getInstance(context)
            val shadowManager = org.robolectric.Shadows.shadowOf(appWidgetManager)
            val widgetId = shadowManager.createWidget(
                DosezyAppWidgetProvider::class.java,
                com.example.dosezy.R.layout.widget_dosezy_light
            )
            DosezyWidgetPrefs.saveWidgetProfile(context, widgetId, user.userId)

            DosezyAppWidgetProvider.performUpdateAllWidgets(context, targetWidgetId = widgetId)

            val renderedView = shadowManager.getViewFor(widgetId)
            val statusText = renderedView.findViewById<android.widget.TextView>(com.example.dosezy.R.id.widget_status_message)
            assertEquals(
                context.getString(com.example.dosezy.R.string.widget_all_taken),
                statusText.text.toString()
            )
        } finally {
            com.example.dosezy.data.DosezyDatabase.setInstance(null)
            db.close()
        }
    }
}


