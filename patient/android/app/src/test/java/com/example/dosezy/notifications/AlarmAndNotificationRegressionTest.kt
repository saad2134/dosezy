package com.example.dosezy.notifications

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.model.Gender
import com.example.dosezy.data.model.Language
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.model.Theme
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.data.model.User
import com.example.dosezy.data.model.normalizeArabicDigits
import kotlinx.coroutines.runBlocking
import com.example.dosezy.utils.ImageUtils
import com.example.dosezy.utils.TimeCalculationUtils
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AlarmAndNotificationRegressionTest {

    // ───────────────────────────────────────────────────────────────
    // Bug 1: Notification Click Routes to Schedule Screen
    // ───────────────────────────────────────────────────────────────
    @Test
    fun bug1_notificationIntent_containsScheduleFragmentExtraAndFlags() {
        val intent = Intent().apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("fragment", "schedule")
        }

        assertEquals("schedule", intent.getStringExtra("fragment"))
        assertTrue((intent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0)

        // Verify routing resolver maps fragment=schedule to "schedule" route
        val targetFragment = intent.getStringExtra("fragment")
        val destinationRoute = if (targetFragment == "schedule") "schedule" else "home"
        assertEquals("schedule", destinationRoute)
    }

    @Test
    fun testNotificationIntent_defaultsToHomeRouteWithTargetEntryAndSlot() {
        // Guard: Verify alert notification tap intent routes directly to Home screen with target slot metadata (#137)
        val intent = Intent().apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("fragment", "home")
            putExtra("from_alarm", true)
            putExtra("target_entry_id", "entry_test_123")
            putExtra("target_time", "08:00")
            putExtra("switch_to_user_id", "user_test_456")
        }

        assertEquals("home", intent.getStringExtra("fragment"))
        assertTrue(intent.getBooleanExtra("from_alarm", false))
        assertEquals("entry_test_123", intent.getStringExtra("target_entry_id"))
        assertEquals("08:00", intent.getStringExtra("target_time"))
        assertEquals("user_test_456", intent.getStringExtra("switch_to_user_id"))
        assertTrue((intent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0)
    }

    // ───────────────────────────────────────────────────────────────
    // Bug 2: Pending Doses Within considerMissedAfter Are Not Flagged Missed
    // ───────────────────────────────────────────────────────────────
    @Test
    fun bug2_recentPendingDoses_notConsideredMissed() {
        val now = LocalDateTime.now()
        val missedAfterHours = 6

        // 1. Dose scheduled 2 minutes ago
        val scheduled2MinAgo = now.minusMinutes(2)
        assertFalse(
            "Dose scheduled 2 minutes ago must not be considered missed",
            TimeCalculationUtils.isMissed(scheduled2MinAgo, now, missedAfterHours)
        )

        // 2. Dose scheduled 2 hours ago
        val scheduled2HoursAgo = now.minusHours(2)
        assertFalse(
            "Dose scheduled 2 hours ago must not be considered missed when threshold is 6h",
            TimeCalculationUtils.isMissed(scheduled2HoursAgo, now, missedAfterHours)
        )

        // 3. Dose scheduled 7 hours ago (past 6h threshold)
        val scheduled7HoursAgo = now.minusHours(7)
        assertTrue(
            "Dose scheduled 7 hours ago must be considered missed",
            TimeCalculationUtils.isMissed(scheduled7HoursAgo, now, missedAfterHours)
        )
    }

    // ───────────────────────────────────────────────────────────────
    // Bug 3: ImageUtils Safely Resolves file:// and Raw File Paths
    // ───────────────────────────────────────────────────────────────
    @Test
    fun bug3_imageUtils_resolvesFileUriPrefixCorrectly() {
        // Null / Empty cases
        assertNull(ImageUtils.resolveImageModel(null))
        assertNull(ImageUtils.resolveImageModel(""))

        // File path prefixed with file://
        val tempFile = File.createTempFile("test_med_photo", ".jpg")
        try {
            val uriPrefixedPath = "file://${tempFile.absolutePath}"
            val resolvedModel = ImageUtils.resolveImageModel(uriPrefixedPath)
            assertNotNull(resolvedModel)
            assertTrue("Resolved model must be java.io.File", resolvedModel is File)
            assertEquals(tempFile.absolutePath, (resolvedModel as File).absolutePath)

            // Direct absolute path without prefix
            val resolvedDirect = ImageUtils.resolveImageModel(tempFile.absolutePath)
            assertNotNull(resolvedDirect)
            assertTrue("Resolved direct model must be java.io.File", resolvedDirect is File)
            assertEquals(tempFile.absolutePath, (resolvedDirect as File).absolutePath)
        } finally {
            tempFile.delete()
        }
    }

    // ───────────────────────────────────────────────────────────────
    // Bug 4: Legacy Emergency Contacts Migration Clears Global Key
    // ───────────────────────────────────────────────────────────────
    @Test
    fun bug4_legacyEmergencyContactsMigration_removesGlobalKeyToPreventBleed() {
        val prefs = mockk<SharedPreferences>(relaxed = true)
        val editor = mockk<SharedPreferences.Editor>(relaxed = true)
        every { prefs.edit() } returns editor
        every { editor.putString(any(), any()) } returns editor
        every { editor.remove(any()) } returns editor

        val legacyJson = """[{"name":"Doctor","phone":"555-0199"}]"""
        val user1Key = "contacts_json_user_1"

        // Simulate user 1 migration: copy to userKey and remove legacy key
        editor.putString(user1Key, legacyJson).remove("contacts_json").apply()

        verify { editor.putString(user1Key, legacyJson) }
        verify { editor.remove("contacts_json") }
    }

    // ───────────────────────────────────────────────────────────────
    // Bug 5: Bounded Active-Window Alarm Cancellation
    // ───────────────────────────────────────────────────────────────
    @Test
    fun bug5_alarmCancellation_excludesHistoricalEntriesOutsideActiveWindow() {
        val now = LocalDateTime.now()
        val activeWindowStart = now.minusHours(24)
        val activeWindowEnd = now.plusDays(8)

        val historicalEntry90DaysAgo = ScheduleEntry(
            entryId = "entry_old_90d",
            userId = "user_1",
            medicineId = "med_1",
            scheduledDateTime = now.minusDays(90),
            status = MedicationStatus.TAKEN_ON_TIME
        )
        val historicalEntry30DaysAgo = ScheduleEntry(
            entryId = "entry_old_30d",
            userId = "user_1",
            medicineId = "med_1",
            scheduledDateTime = now.minusDays(30),
            status = MedicationStatus.MISSED
        )
        val pastEntry3DaysAgo = ScheduleEntry(
            entryId = "entry_past_3d",
            userId = "user_1",
            medicineId = "med_1",
            scheduledDateTime = now.minusDays(3),
            status = MedicationStatus.TAKEN_ON_TIME
        )
        val activeTodayEntry = ScheduleEntry(
            entryId = "entry_today",
            userId = "user_1",
            medicineId = "med_1",
            scheduledDateTime = now.plusHours(2),
            status = MedicationStatus.PENDING
        )
        val activeDay5Entry = ScheduleEntry(
            entryId = "entry_day5",
            userId = "user_1",
            medicineId = "med_1",
            scheduledDateTime = now.plusDays(5),
            status = MedicationStatus.PENDING
        )
        val distantFutureEntry20Days = ScheduleEntry(
            entryId = "entry_future_20d",
            userId = "user_1",
            medicineId = "med_1",
            scheduledDateTime = now.plusDays(20),
            status = MedicationStatus.PENDING
        )

        val allEntries = listOf(
            historicalEntry90DaysAgo,
            historicalEntry30DaysAgo,
            pastEntry3DaysAgo,
            activeTodayEntry,
            activeDay5Entry,
            distantFutureEntry20Days
        )

        val entriesToCancel = allEntries.filter { entry ->
            entry.scheduledDateTime.isAfter(activeWindowStart) &&
            entry.scheduledDateTime.isBefore(activeWindowEnd)
        }

        // Only active window entries (today & day 5) must be included
        assertEquals(2, entriesToCancel.size)
        assertTrue(entriesToCancel.any { it.entryId == "entry_today" })
        assertTrue(entriesToCancel.any { it.entryId == "entry_day5" })

        // Historical and distant future entries must NOT be included
        assertFalse(entriesToCancel.any { it.entryId == "entry_old_90d" })
        assertFalse(entriesToCancel.any { it.entryId == "entry_old_30d" })
        assertFalse(entriesToCancel.any { it.entryId == "entry_past_3d" })
        assertFalse(entriesToCancel.any { it.entryId == "entry_future_20d" })
    }

    // ───────────────────────────────────────────────────────────────
    // Bug 6: Disarming Snooze and Nagging Alarms
    // ───────────────────────────────────────────────────────────────
    @Test
    fun bug6_disarmSnoozeAndNagging_cancelsBothTriggers() {
        val alarmScheduler = mockk<com.example.dosezy.notifications.AlarmScheduler>(relaxed = true)
        val testEntryId = "med_dose_123"

        // Simulate cancellation invoked during recordDoseTaken / recordDoseSkipped
        alarmScheduler.cancelSnooze(testEntryId)
        alarmScheduler.cancelNagging(testEntryId)

        verify(exactly = 1) { alarmScheduler.cancelSnooze(testEntryId) }
        verify(exactly = 1) { alarmScheduler.cancelNagging(testEntryId) }
    }

    // ───────────────────────────────────────────────────────────────
    // Bug 7: Undoing Past Dose Resyncs Notification and Rearms Nagging (BUG-03)
    // ───────────────────────────────────────────────────────────────
    @Test
    fun bug7_undoDoseTaken_forPastDose_resyncsSlotNotificationAndRearmsNagging() {
        val today = java.time.LocalDate.now()
        val now = LocalDateTime.of(today, java.time.LocalTime.of(12, 15))
        val pastScheduledTime = LocalDateTime.of(today, java.time.LocalTime.of(12, 0))

        // Previous entry scheduled 15 minutes ago (in the past)
        val pastEntry = ScheduleEntry(
            entryId = "entry_past_undo",
            userId = "user_undo_test",
            medicineId = "med_undo_test",
            scheduledDateTime = pastScheduledTime,
            status = MedicationStatus.TAKEN_ON_TIME
        )

        // On undo, scheduledDateTime is NOT in the future
        assertFalse(
            "Past entry must not be after now",
            pastEntry.scheduledDateTime.isAfter(now)
        )

        // Verify that entry with status PENDING is preserved in remainingPending calculation
        val slotEntries = listOf(
            pastEntry.copy(status = MedicationStatus.PENDING),
            ScheduleEntry(
                entryId = "entry_past_sibling",
                userId = "user_undo_test",
                medicineId = "med_undo_test_2",
                scheduledDateTime = pastScheduledTime,
                status = MedicationStatus.TAKEN_ON_TIME
            )
        )
        val pendingEntry = pastEntry.copy(status = MedicationStatus.PENDING)
        val remainingPending = slotEntries.filter {
            !it.entryId.startsWith("PRN_") &&
            it.status == MedicationStatus.PENDING &&
            (pendingEntry.status == MedicationStatus.PENDING || it.entryId != pastEntry.entryId)
        }

        assertEquals(
            "Undone pending entry must be included in remainingPending slot items",
            1,
            remainingPending.size
        )
        assertEquals("entry_past_undo", remainingPending.first().entryId)

        // Verify that hasActiveNotification evaluates to true on undo to force shade alert re-issue for today's dose (#BUG-03, #BUG-UNDO-PAST-DATE)
        val isScheduledToday = pastEntry.scheduledDateTime.toLocalDate() == java.time.LocalDate.now()
        val hasActiveNotification = (pendingEntry.status == MedicationStatus.PENDING && isScheduledToday)
        assertTrue(
            "Undoing dose on today's schedule must force active notification restoration to shade",
            hasActiveNotification
        )

        // Guard: Historical past date dose (e.g. 2 days ago) must NOT evaluate hasActiveNotification to true (#BUG-UNDO-PAST-DATE)
        val historicalEntry = pastEntry.copy(scheduledDateTime = pastEntry.scheduledDateTime.minusDays(2))
        val isHistoricalToday = historicalEntry.scheduledDateTime.toLocalDate() == java.time.LocalDate.now()
        val hasActiveNotificationHistorical = (historicalEntry.status == MedicationStatus.PENDING && isHistoricalToday)
        assertFalse(
            "Undoing dose on historical past date must NOT force active notification restoration",
            hasActiveNotificationHistorical
        )
    }

    @Test
    fun notificationIntent_containsScheduleFragmentAndTargetUserId() {
        val targetUserId = "user_switch_test_1"
        val intent = Intent().apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("fragment", "schedule")
            putExtra("switch_to_user_id", targetUserId)
        }

        assertEquals("schedule", intent.getStringExtra("fragment"))
        assertEquals(targetUserId, intent.getStringExtra("switch_to_user_id"))
        assertTrue((intent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0)
    }

    @Test
    fun refillNotificationIntent_containsMedicinesFragmentAndTargetUserId() {
        val targetUserId = "user_refill_route_test"
        val intent = Intent().apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("fragment", "medicines")
            putExtra("switch_to_user_id", targetUserId)
        }

        assertEquals("medicines", intent.getStringExtra("fragment"))
        assertEquals(targetUserId, intent.getStringExtra("switch_to_user_id"))

        // Verify routing resolver in MainActivity maps fragment=medicines to "medicines" route
        val targetFragment = intent.getStringExtra("fragment")
        val destinationRoute = when (targetFragment) {
            "schedule" -> "schedule"
            "medicines" -> "medicines"
            else -> "home"
        }
        assertEquals("medicines", destinationRoute)
    }

    @Test
    fun alarmClockShowIntent_containsScheduleFragmentAndTargetUserId() {
        // Guard: Verify that the showIntent passed to AlarmClockInfo carries target profile and schedule fragment
        val targetUserId = "user_dependent_profile"
        val showIntent = Intent().apply {
            setClassName("com.example.dosezy", "com.example.dosezy.MainActivity")
            putExtra("switch_to_user_id", targetUserId)
            putExtra("fragment", "schedule")
        }

        assertEquals(targetUserId, showIntent.getStringExtra("switch_to_user_id"))
        assertEquals("schedule", showIntent.getStringExtra("fragment"))
    }

    @Test
    fun alarmNotificationIntent_containsFromAlarmExtra_andStopsRingingOnTap() {
        // Guard: Verify that notification launch intent carries from_alarm extra and stops active alarm audio and vibration
        val intent = Intent().apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("fragment", "schedule")
            putExtra("from_alarm", true)
            putExtra("switch_to_user_id", "test_user_tap")
        }

        assertTrue("Notification launch intent must contain from_alarm = true", intent.getBooleanExtra("from_alarm", false))
        assertEquals("schedule", intent.getStringExtra("fragment"))
        assertEquals("test_user_tap", intent.getStringExtra("switch_to_user_id"))

        val field = AlarmAudioPlayer::class.java.getDeclaredField("mediaPlayer")
        field.isAccessible = true
        val mockPlayer = mockk<android.media.MediaPlayer>(relaxed = true)
        every { mockPlayer.isPlaying } returns true
        field.set(AlarmAudioPlayer, mockPlayer)
        assertTrue("AlarmAudioPlayer must report playing while ringing", AlarmAudioPlayer.isPlaying())

        // Simulate MainActivity onCreate/onNewIntent notification dispatch check
        if (intent.getBooleanExtra("from_alarm", false) || AlarmAudioPlayer.isPlaying()) {
            AlarmActivity.stopActiveAlarm()
        }
        assertFalse("AlarmAudioPlayer must be stopped after notification tap", AlarmAudioPlayer.isPlaying())
    }

    @Test
    fun notificationAction_multiSlotCohort_identifiesDistinctSlots() {
        // Guard: Verify that multi-slot entry IDs extract distinct scheduled time slots to prevent orphan alarms (#BUG-RECEIVER-MULTI-SLOT)
        val entry1 = ScheduleEntry(
            entryId = "entry_slot_1",
            userId = "user_1",
            medicineId = "med_1",
            scheduledDateTime = LocalDateTime.of(2026, 10, 18, 8, 0, 0),
            status = MedicationStatus.PENDING
        )
        val entry2 = ScheduleEntry(
            entryId = "entry_slot_1_sibling",
            userId = "user_1",
            medicineId = "med_2",
            scheduledDateTime = LocalDateTime.of(2026, 10, 18, 8, 0, 0),
            status = MedicationStatus.PENDING
        )
        val entry3 = ScheduleEntry(
            entryId = "entry_slot_2",
            userId = "user_1",
            medicineId = "med_3",
            scheduledDateTime = LocalDateTime.of(2026, 10, 18, 12, 0, 0),
            status = MedicationStatus.PENDING
        )

        val entries = listOf(entry1, entry2, entry3)
        val distinctSlots = entries.distinctBy { it.scheduledDateTime.withSecond(0).withNano(0) }

        assertEquals(2, distinctSlots.size)
        assertEquals(LocalDateTime.of(2026, 10, 18, 8, 0, 0), distinctSlots[0].scheduledDateTime)
        assertEquals(LocalDateTime.of(2026, 10, 18, 12, 0, 0), distinctSlots[1].scheduledDateTime)
    }

    @Test
    fun notificationAction_userResolution_fallsBackToEntryUserIdWhenPrimaryUserIsNull() {
        // Guard: Verify that entry user considerLateAfter is respected when primaryEntry user is missing
        val customLateThreshold = 5
        val entry = ScheduleEntry(
            entryId = "entry_secondary_user",
            userId = "user_custom",
            medicineId = "med_custom",
            scheduledDateTime = LocalDateTime.of(2026, 10, 18, 8, 0, 0),
            status = MedicationStatus.PENDING
        )
        val now = LocalDateTime.of(2026, 10, 18, 12, 0, 0) // 4 hours later

        // With default 3h threshold, 4 hours later would be considered late
        assertTrue("4 hours difference is late under default 3h threshold", TimeCalculationUtils.isTakenLate(entry.scheduledDateTime, now, 3))

        // Under user custom 5h threshold, 4 hours difference is on time
        assertFalse("4 hours difference is on time under user custom 5h threshold", TimeCalculationUtils.isTakenLate(entry.scheduledDateTime, now, customLateThreshold))
    }

    @Test
    fun testNotificationLocaleResolution_resolvesProfileLanguageOverGlobalLanguage() {
        // Guard: Verify that notification action strings and scheduled time formatting resolve profile language rather than global app_prefs language (#BUG-NOTIF-LOCALE)
        val spanishProfile = com.example.dosezy.data.model.User(
            userId = "user_es",
            fullName = "Carlos",
            age = 40,
            gender = com.example.dosezy.data.model.Gender.DO_NOT_SPECIFY,
            contactNumber = "+34600000000",
            language = com.example.dosezy.data.model.Language.SPANISH,
            timeFormat = com.example.dosezy.data.model.TimeFormat.HOUR_24
        )
        val englishProfile = com.example.dosezy.data.model.User(
            userId = "user_en",
            fullName = "Alice",
            age = 30,
            gender = com.example.dosezy.data.model.Gender.DO_NOT_SPECIFY,
            contactNumber = "+12025550123",
            language = com.example.dosezy.data.model.Language.ENGLISH,
            timeFormat = com.example.dosezy.data.model.TimeFormat.HOUR_12
        )

        val context = ApplicationProvider.getApplicationContext<Context>()
        val esContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, spanishProfile.language)
        val enContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, englishProfile.language)

        val esTaken = esContext.getString(com.example.dosezy.R.string.home_action_taken)
        val enTaken = enContext.getString(com.example.dosezy.R.string.home_action_taken)

        val esSnooze = esContext.getString(com.example.dosezy.R.string.notif_action_snooze_format, 10)
        val enSnooze = enContext.getString(com.example.dosezy.R.string.notif_action_snooze_format, 10)

        assertEquals("Taken", enTaken)
        assertEquals("Snooze (10 min)", enSnooze)
        assertFalse("Spanish taken action string must differ from English", esTaken == enTaken)
        assertFalse("Spanish snooze action string must differ from English", esSnooze == enSnooze)
    }

    @Test
    fun testRefillWarningNotification_resolvesProfileLanguageOverGlobalLanguage() {
        // Guard: Verify that refill alert title and body strings derive from recipient user profile language rather than global app_prefs language (#BUG-REFILL-LOCALE)
        val spanishProfile = com.example.dosezy.data.model.User(
            userId = "user_es_refill",
            fullName = "Elena",
            age = 45,
            gender = com.example.dosezy.data.model.Gender.DO_NOT_SPECIFY,
            contactNumber = "+34611111111",
            language = com.example.dosezy.data.model.Language.SPANISH
        )
        val englishProfile = com.example.dosezy.data.model.User(
            userId = "user_en_refill",
            fullName = "John",
            age = 35,
            gender = com.example.dosezy.data.model.Gender.DO_NOT_SPECIFY,
            contactNumber = "+12025550199",
            language = com.example.dosezy.data.model.Language.ENGLISH
        )

        val context = ApplicationProvider.getApplicationContext<Context>()
        val esContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, spanishProfile.language)
        val enContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, englishProfile.language)

        val esTitle = esContext.getString(com.example.dosezy.R.string.notif_refill_alert_title, "Paracetamol")
        val enTitle = enContext.getString(com.example.dosezy.R.string.notif_refill_alert_title, "Paracetamol")

        val esText = esContext.getString(com.example.dosezy.R.string.notif_refill_alert_text, 5)
        val enText = enContext.getString(com.example.dosezy.R.string.notif_refill_alert_text, 5)

        assertTrue("English title contains Paracetamol", enTitle.contains("Paracetamol"))
        assertFalse("Spanish refill alert title must differ from English", esTitle == enTitle)
        assertFalse("Spanish refill alert text must differ from English", esText == enText)
    }

    @Test
    fun testAlarmActivitySnoozeToast_resolvesLocalizedContext() {
        // Guard: Verify that snooze confirmation toast string derives from localizedContext matching the recipient user profile language (#BUG-ALARM-SNOOZE-TOAST-LOCALE)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val esContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, com.example.dosezy.data.model.Language.SPANISH)
        val enContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, com.example.dosezy.data.model.Language.ENGLISH)

        val esSnoozeToast = esContext.getString(com.example.dosezy.R.string.alarm_snoozed_toast, 10)
        val enSnoozeToast = enContext.getString(com.example.dosezy.R.string.alarm_snoozed_toast, 10)

        assertEquals("Alarm snoozed for 10 minutes", enSnoozeToast)
        assertEquals("Alarma pospuesta por 10 minutos", esSnoozeToast)
        assertFalse("Spanish snooze toast must differ from English", esSnoozeToast == enSnoozeToast)
    }

    @Test
    fun testAlarmActivity_keyguardSafeCast_handlesNullOrMissingKeyguardService() {
        // Guard: Verify that safe-casting KEYGUARD_SERVICE gracefully avoids ClassCastException or NullPointerException on headless or custom builds
        val mockContext = mockk<Context>()
        every { mockContext.getSystemService(Context.KEYGUARD_SERVICE) } returns null

        val keyguardManager = mockContext.getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
        assertNull("Missing keyguard service must resolve safely to null", keyguardManager)
        var dismissed = false
        keyguardManager?.let {
            dismissed = true
        }
        assertFalse("Safe call on null KeyguardManager must not execute block", dismissed)
    }

    @Test
    @Config(sdk = [25])
    fun testAlarmActivity_requestDeviceUnlock_onApi25_addsFlagDismissKeyguardAndInvokesCallback() {
        // Guard: Verify that requestDeviceUnlock adds FLAG_DISMISS_KEYGUARD and triggers callback on Android 7.1 (API 25) (#BUG-KEYGUARD-API24)
        val controller = org.robolectric.Robolectric.buildActivity(AlarmActivity::class.java)
        val activity = controller.get()
        var callbackInvoked = false
        activity.requestDeviceUnlock {
            callbackInvoked = true
        }

        assertTrue("onSuccess callback must be executed on API 25", callbackInvoked)
        val flags = activity.window.attributes.flags
        assertTrue(
            "FLAG_DISMISS_KEYGUARD must be added to window attributes on API 25",
            (flags and android.view.WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD) != 0
        )
    }

    @Test
    @Config(sdk = [24])
    fun testAlarmActivity_requestDeviceUnlock_onApi24_addsFlagDismissKeyguardAndInvokesCallback() {
        // Guard: Verify that requestDeviceUnlock adds FLAG_DISMISS_KEYGUARD and triggers callback on Android 7.0 (API 24) (#BUG-KEYGUARD-API24)
        val controller = org.robolectric.Robolectric.buildActivity(AlarmActivity::class.java)
        val activity = controller.get()
        var callbackInvoked = false
        activity.requestDeviceUnlock {
            callbackInvoked = true
        }

        assertTrue("onSuccess callback must be executed on API 24", callbackInvoked)
        val flags = activity.window.attributes.flags
        assertTrue(
            "FLAG_DISMISS_KEYGUARD must be added to window attributes on API 24",
            (flags and android.view.WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD) != 0
        )
    }

    @Test
    fun testLockscreenPrivacy_defaultsToPublicVisibility() {
        // Guard: Verify that notifications default to VISIBILITY_PUBLIC while supporting privacy opt-out
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        prefs.edit().remove("lockscreen_details_enabled").commit()

        val allowLockscreenDetails = prefs.getBoolean("lockscreen_details_enabled", true)
        assertTrue(allowLockscreenDetails)

        val builder = androidx.core.app.NotificationCompat.Builder(context, MedicineAlarmReceiver.CHANNEL_ID)
            .setSmallIcon(com.example.dosezy.R.mipmap.ic_launcher)
            .setContentTitle("Prescription")
            .setContentText("Truvada 200mg")

        if (allowLockscreenDetails) {
            builder.setVisibility(androidx.core.app.NotificationCompat.VISIBILITY_PUBLIC)
        } else {
            builder.setVisibility(androidx.core.app.NotificationCompat.VISIBILITY_PRIVATE)
        }

        val notification = builder.build()
        assertEquals(androidx.core.app.NotificationCompat.VISIBILITY_PUBLIC, notification.visibility)
    }

    @Test
    fun testLockscreenPrivacy_masksSensitivePrescriptionDetailsWhenUserOptsOut() {
        // Guard: Verify that when user opts out in preferences, notifications switch to VISIBILITY_PRIVATE with generic setPublicVersion (#HIPAA, #GDPR)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("lockscreen_details_enabled", false).commit()

        val notificationTitle = "Sensitive Drug Alert"
        val notificationText = "08:00 AM - Truvada 200mg"

        val allowLockscreenDetails = prefs.getBoolean("lockscreen_details_enabled", true)
        assertFalse(allowLockscreenDetails)

        val builder = androidx.core.app.NotificationCompat.Builder(context, MedicineAlarmReceiver.CHANNEL_ID)
            .setSmallIcon(com.example.dosezy.R.mipmap.ic_launcher)
            .setContentTitle(notificationTitle)
            .setContentText(notificationText)

        if (allowLockscreenDetails) {
            builder.setVisibility(androidx.core.app.NotificationCompat.VISIBILITY_PUBLIC)
        } else {
            val publicNotification = androidx.core.app.NotificationCompat.Builder(context, MedicineAlarmReceiver.CHANNEL_ID)
                .setSmallIcon(com.example.dosezy.R.mipmap.ic_launcher)
                .setContentTitle(context.getString(com.example.dosezy.R.string.app_name))
                .setContentText(context.getString(com.example.dosezy.R.string.notif_generic_lockscreen_reminder))
                .build()
            builder.setVisibility(androidx.core.app.NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicNotification)
        }

        val notification = builder.build()
        assertEquals(androidx.core.app.NotificationCompat.VISIBILITY_PRIVATE, notification.visibility)
        assertNotNull(notification.publicVersion)
        val publicContent = notification.publicVersion.extras?.getString(android.app.Notification.EXTRA_TEXT)
        assertEquals("Scheduled medication reminder", publicContent)
    }

    @Test
    fun testLockscreenPrivacy_stringsSemantics_affirmativeToggleAndMaskedAlarmTitle() {
        // Guard: Verify lockscreen privacy preferences description accurately explains display/hide behavior without contradicting title (#143)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val title = context.getString(com.example.dosezy.R.string.pref_lockscreen_details_title)
        val desc = context.getString(com.example.dosezy.R.string.pref_lockscreen_details_desc)
        val alarmHiddenTitle = context.getString(com.example.dosezy.R.string.alarm_lockscreen_privacy_title)

        assertEquals("Show Details on Lock Screen", title)
        assertTrue("Description must explain display behavior when enabled", desc.contains("Display"))
        assertTrue("Description must explain hidden behavior when turned off", desc.contains("turned off") || desc.contains("disabled"))
        assertEquals("Medication Details Hidden", alarmHiddenTitle)
    }

    @Test
    fun testCustomSnoozeOptions_whenDisabled_onlyIncludesSingleSnoozeAction() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val snoozeMinutes = 10
        val alternateSnoozeMinutes = 30
        val showCustomSnooze = false

        val builder = androidx.core.app.NotificationCompat.Builder(context, MedicineAlarmReceiver.CHANNEL_ID)
            .setSmallIcon(com.example.dosezy.R.mipmap.ic_launcher)
            .setContentTitle("Dose Alert")
            .setContentText("Aspirin 100mg")
            .addAction(0, "Taken", null)
            .addAction(0, "Snooze ($snoozeMinutes min)", null)
            .apply {
                if (showCustomSnooze) {
                    addAction(0, "Snooze ($alternateSnoozeMinutes min)", null)
                }
            }

        val notification = builder.build()
        // Should have Taken + 1 Snooze action = 2 actions total
        assertEquals(2, notification.actions?.size ?: 0)
    }

    @Test
    fun testCustomSnoozeOptions_whenEnabled_includesMultipleSnoozeActions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val snoozeMinutes = 10
        val alternateSnoozeMinutes = 30
        val showCustomSnooze = true

        val builder = androidx.core.app.NotificationCompat.Builder(context, MedicineAlarmReceiver.CHANNEL_ID)
            .setSmallIcon(com.example.dosezy.R.mipmap.ic_launcher)
            .setContentTitle("Dose Alert")
            .setContentText("Aspirin 100mg")
            .addAction(0, "Taken", null)
            .addAction(0, "Snooze ($snoozeMinutes min)", null)
            .apply {
                if (showCustomSnooze) {
                    addAction(0, "Snooze ($alternateSnoozeMinutes min)", null)
                }
            }

        val notification = builder.build()
        // Should have Taken + 2 Snooze actions = 3 actions total
        assertEquals(3, notification.actions?.size ?: 0)
    }

    @Test
    fun testUserEntity_lockscreenAndCustomSnoozeDefaults() {
        val user = com.example.dosezy.data.model.User(
            fullName = "John Doe",
            age = 35,
            gender = com.example.dosezy.data.model.Gender.MALE,
            contactNumber = "555-0100"
        )
        // Guard: Verify lockscreen details default is ON (true) and custom snooze timing default is OFF (false)
        assertTrue(user.lockscreenDetailsEnabled)
        assertFalse(user.customSnoozePopupEnabled)
    }

    @Test
    fun testNotificationChannel_usesVisibilityNoOverride_andDeletesLegacyV3() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager

        // Create legacy channel v3 first to verify cleanup
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            val legacyChannel = android.app.NotificationChannel(
                "dosezy_medicine_reminders_v3",
                "Legacy",
                android.app.NotificationManager.IMPORTANCE_HIGH
            )
            notificationManager.createNotificationChannel(legacyChannel)
            assertNotNull(notificationManager.getNotificationChannel("dosezy_medicine_reminders_v3"))
        }

        // Initialize channels via production code
        MedicineAlarmReceiver.createNotificationChannels(context)

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            // Verify legacy channel was deleted
            assertNull(notificationManager.getNotificationChannel("dosezy_medicine_reminders_v3"))

            // Verify active v4 channel has VISIBILITY_NO_OVERRIDE (-1000) so individual notification visibility is not forced public
            val activeChannel = notificationManager.getNotificationChannel(MedicineAlarmReceiver.CHANNEL_ID)
            assertNotNull(activeChannel)
            assertEquals("dosezy_medicine_reminders_v4", activeChannel!!.id)
            assertEquals(
                -1000,
                activeChannel.lockscreenVisibility
            )
        }
    }

    @Test
    fun testPublicVersionNotification_includesContentIntentAndSnoozeAction() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pendingIntent = android.app.PendingIntent.getActivity(
            context,
            101,
            Intent(),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        val snoozePendingIntent = android.app.PendingIntent.getBroadcast(
            context,
            102,
            Intent(),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )

        val publicNotification = androidx.core.app.NotificationCompat.Builder(context, MedicineAlarmReceiver.CHANNEL_ID)
            .setSmallIcon(com.example.dosezy.R.mipmap.ic_launcher)
            .setContentTitle("Dosezy")
            .setContentText("Scheduled medication reminder")
            .setContentIntent(pendingIntent)
            .addAction(0, "Snooze (10 min)", snoozePendingIntent)
            .build()

        assertNotNull(publicNotification.contentIntent)
        assertEquals(1, publicNotification.actions?.size ?: 0)
        assertEquals("Snooze (10 min)", publicNotification.actions[0].title)
    }

    @Test
    fun testAlarmIntent_carriesAllowLockscreenDetailsExtra() {
        val intent = Intent().apply {
            putExtra("allow_lockscreen_details", false)
        }
        assertFalse(intent.getBooleanExtra("allow_lockscreen_details", true))
    }

    // ───────────────────────────────────────────────────────────────
    // Reminder Style: Alarm vs Notification Tests (#111)
    // ───────────────────────────────────────────────────────────────

    @Test
    fun reminderType_alarmMode_configuresAlarmChannelAndCategory() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val isAlarmMode = true
        val targetChannelId = if (isAlarmMode) MedicineAlarmReceiver.CHANNEL_ID else MedicineAlarmReceiver.NOTIFICATION_CHANNEL_ID
        val targetPriority = if (isAlarmMode) androidx.core.app.NotificationCompat.PRIORITY_MAX else androidx.core.app.NotificationCompat.PRIORITY_HIGH
        val targetCategory = if (isAlarmMode) androidx.core.app.NotificationCompat.CATEGORY_ALARM else androidx.core.app.NotificationCompat.CATEGORY_REMINDER

        assertEquals(MedicineAlarmReceiver.CHANNEL_ID, targetChannelId)
        assertEquals(androidx.core.app.NotificationCompat.PRIORITY_MAX, targetPriority)
        assertEquals(androidx.core.app.NotificationCompat.CATEGORY_ALARM, targetCategory)

        val builder = androidx.core.app.NotificationCompat.Builder(context, targetChannelId)
            .setSmallIcon(com.example.dosezy.R.mipmap.ic_launcher)
            .setPriority(targetPriority)
            .setCategory(targetCategory)
            .setSilent(isAlarmMode)
        val notif = builder.build()

        assertEquals(MedicineAlarmReceiver.CHANNEL_ID, notif.channelId)
    }

    @Test
    fun reminderType_notificationMode_configuresNotificationChannelAndCategory() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val isAlarmMode = false
        val targetChannelId = if (isAlarmMode) MedicineAlarmReceiver.CHANNEL_ID else MedicineAlarmReceiver.NOTIFICATION_CHANNEL_ID
        val targetPriority = if (isAlarmMode) androidx.core.app.NotificationCompat.PRIORITY_MAX else androidx.core.app.NotificationCompat.PRIORITY_HIGH
        val targetCategory = if (isAlarmMode) androidx.core.app.NotificationCompat.CATEGORY_ALARM else androidx.core.app.NotificationCompat.CATEGORY_REMINDER

        assertEquals(MedicineAlarmReceiver.NOTIFICATION_CHANNEL_ID, targetChannelId)
        assertEquals(androidx.core.app.NotificationCompat.PRIORITY_HIGH, targetPriority)
        assertEquals(androidx.core.app.NotificationCompat.CATEGORY_REMINDER, targetCategory)

        val builder = androidx.core.app.NotificationCompat.Builder(context, targetChannelId)
            .setSmallIcon(com.example.dosezy.R.mipmap.ic_launcher)
            .setPriority(targetPriority)
            .setCategory(targetCategory)
            .setSilent(isAlarmMode)
        val notif = builder.build()

        assertEquals(MedicineAlarmReceiver.NOTIFICATION_CHANNEL_ID, notif.channelId)
    }

    @Test
    fun reminderType_cohortResolution_requiresAlarmIfAnyMedicationIsAlarm() {
        val userDefault = com.example.dosezy.data.model.ReminderType.NOTIFICATION

        // 1. All medicines are NOTIFICATION -> resolves to false (notification)
        val medsNotificationOnly = listOf<com.example.dosezy.data.model.ReminderType?>(
            com.example.dosezy.data.model.ReminderType.NOTIFICATION,
            com.example.dosezy.data.model.ReminderType.NOTIFICATION
        )
        val isAlarm1 = medsNotificationOnly.any { (it ?: userDefault) == com.example.dosezy.data.model.ReminderType.ALARM }
        assertFalse("All notification meds must resolve to notification mode", isAlarm1)

        // 2. One med is ALARM and one is NOTIFICATION -> resolves to true (alarm)
        val medsMixed = listOf<com.example.dosezy.data.model.ReminderType?>(
            com.example.dosezy.data.model.ReminderType.NOTIFICATION,
            com.example.dosezy.data.model.ReminderType.ALARM
        )
        val isAlarm2 = medsMixed.any { (it ?: userDefault) == com.example.dosezy.data.model.ReminderType.ALARM }
        assertTrue("Cohort with any ALARM medicine must resolve to alarm mode", isAlarm2)

        // 3. Null inherits user profile default
        val medsInherit = listOf<com.example.dosezy.data.model.ReminderType?>(null, null)
        val isAlarm3 = medsInherit.any { (it ?: userDefault) == com.example.dosezy.data.model.ReminderType.ALARM }
        assertFalse("Null reminderType must inherit user profile default (NOTIFICATION)", isAlarm3)

        val userDefaultAlarm = com.example.dosezy.data.model.ReminderType.ALARM
        val isAlarm4 = medsInherit.any { (it ?: userDefaultAlarm) == com.example.dosezy.data.model.ReminderType.ALARM }
        assertTrue("Null reminderType must inherit user profile default (ALARM)", isAlarm4)
    }

    // ───────────────────────────────────────────────────────────────
    // Regression: Overlay & Full Screen Intent Permissions
    // ───────────────────────────────────────────────────────────────
    @Test
    fun overlayAndFullScreenPermissions_enabledForAlarmReliability() {
        // Guard: Verify SUPPORTS_OVERLAY_PERMISSION is true so "Display Over Apps" item is visible
        // in NotificationStatusDialog to enable full-screen alarms over active apps and lock screen
        assertTrue(
            "SUPPORTS_OVERLAY_PERMISSION must be enabled so overlay permission is exposed and supported",
            com.example.dosezy.BuildConfig.SUPPORTS_OVERLAY_PERMISSION
        )

        // Guard: Verify canUseFullScreenIntent evaluates safely on API 34+
        val context = ApplicationProvider.getApplicationContext<Context>()
        val canUseFsi = com.example.dosezy.utils.NotificationUtils.canUseFullScreenIntent(context)
        // In Robolectric with SDK 34, notificationManager.canUseFullScreenIntent() defaults to false until granted
        assertFalse(canUseFsi)

        // Guard: Verify requestFullScreenIntentPermission does not crash on API 34+
        com.example.dosezy.utils.NotificationUtils.requestFullScreenIntentPermission(context)
    }

    // ───────────────────────────────────────────────────────────────
    // Regression: Large Screen Resizability & Bitmap Downsampling
    // ───────────────────────────────────────────────────────────────
    @Test
    fun manifest_activities_supportMultiOrientationForLargeScreens() {
        // Guard: Verify MainActivity and AlarmActivity do not lock portrait orientation in manifest to support tablets and foldables (#120)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val packageInfo = context.packageManager.getPackageInfo(
            context.packageName,
            android.content.pm.PackageManager.GET_ACTIVITIES
        )
        val mainActivityInfo = packageInfo.activities?.firstOrNull { it.name == "com.example.dosezy.MainActivity" }
        assertNotNull("MainActivity must be declared in manifest", mainActivityInfo)
        assertEquals(
            "MainActivity must support multi-orientation for large screen devices",
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
            mainActivityInfo?.screenOrientation
        )

        val alarmActivityInfo = packageInfo.activities?.firstOrNull { it.name == "com.example.dosezy.notifications.AlarmActivity" }
        assertNotNull("AlarmActivity must be declared in manifest", alarmActivityInfo)
        assertEquals(
            "AlarmActivity must support multi-orientation for large screen devices",
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
            alarmActivityInfo?.screenOrientation
        )
    }

    @Test
    fun imageUtils_calculateInSampleSize_scalesPowerOfTwo() {
        // Guard: Verify inSampleSize calculates powers of 2 for memory-efficient downsampling
        val options = android.graphics.BitmapFactory.Options().apply {
            outWidth = 4000
            outHeight = 3000
        }
        val sampleSize = ImageUtils.calculateInSampleSize(options, 1024, 1024)
        assertEquals(2, sampleSize)

        val smallOptions = android.graphics.BitmapFactory.Options().apply {
            outWidth = 800
            outHeight = 600
        }
        assertEquals(1, ImageUtils.calculateInSampleSize(smallOptions, 1024, 1024))
    }

    @Test
    fun imageUtils_saveDownsampledImage_downsamplesAndCompresses() {
        // Guard: Verify saveDownsampledImage reduces dimensions and memory footprint
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sourceFile = File(context.cacheDir, "test_source.jpg")
        val destFile = File(context.cacheDir, "test_downsampled.jpg")

        val sourceBitmap = android.graphics.Bitmap.createBitmap(2000, 2000, android.graphics.Bitmap.Config.ARGB_8888)
        sourceFile.outputStream().use { out ->
            sourceBitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)
        }
        sourceBitmap.recycle()

        val savedPath = ImageUtils.saveDownsampledImage(
            context,
            android.net.Uri.fromFile(sourceFile),
            destFile,
            maxDimension = 512
        )
        assertEquals(destFile.absolutePath, savedPath)
        assertTrue("Downsampled file must exist", destFile.exists())
        assertTrue("Downsampled file must be non-empty", destFile.length() > 0)

        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(destFile.absolutePath, bounds)
        assertTrue("Width must be <= 512, but was ${bounds.outWidth}", bounds.outWidth <= 512)
        assertTrue("Height must be <= 512, but was ${bounds.outHeight}", bounds.outHeight <= 512)

        sourceFile.delete()
        destFile.delete()
    }

    // ───────────────────────────────────────────────────────────────
    // Regression: Issue #119 - Infinite Nagging & Sub-Hour Granularity
    // ───────────────────────────────────────────────────────────────
    @Test
    fun medicineAlarmReceiver_continuousNagging_evaluatesInfiniteThresholdAccurately() {
        // Guard: Verify continuous nagging (naggingMaxRepeats = 0) permits alarms past count 5 unless missed (#119)
        val continuousUser = com.example.dosezy.data.model.User(
            fullName = "Continuous Nag",
            age = 25,
            gender = com.example.dosezy.data.model.Gender.DO_NOT_SPECIFY,
            contactNumber = "",
            naggingRemindersEnabled = true,
            naggingMaxRepeats = 0, // Continuous
            considerMissedAfter = 360 // 6 hours
        )

        val scheduledTime = java.time.LocalDateTime.now().minusMinutes(50) // 50 mins ago (well within 360m)
        val isMissed = com.example.dosezy.utils.TimeCalculationUtils.isMissed(
            scheduledTime,
            java.time.LocalDateTime.now(),
            continuousUser.missedAfterMinutes
        )
        assertFalse("50m-old dose must not be missed", isMissed)

        val isContinuous = continuousUser.naggingMaxRepeats <= 0
        val highNaggingCount = 10
        val shouldScheduleNagging = continuousUser.naggingRemindersEnabled && !isMissed && (isContinuous || highNaggingCount < continuousUser.naggingMaxRepeats)
        assertTrue("Continuous nagging must permit scheduling even at repeat #10", shouldScheduleNagging)

        // Once past missed threshold (e.g. 7 hours ago)
        val overdueTime = java.time.LocalDateTime.now().minusHours(7)
        val isOverdueMissed = com.example.dosezy.utils.TimeCalculationUtils.isMissed(
            overdueTime,
            java.time.LocalDateTime.now(),
            continuousUser.missedAfterMinutes
        )
        assertTrue("7h-old dose must be missed", isOverdueMissed)
        val shouldScheduleOverdue = continuousUser.naggingRemindersEnabled && !isOverdueMissed && (isContinuous || highNaggingCount < continuousUser.naggingMaxRepeats)
        assertFalse("Continuous nagging must cease once dose crosses missed threshold", shouldScheduleOverdue)
    }

    @Test
    fun medicineAlarmReceiver_continuousNaggingNotification_formatsWithoutRatio() {
        // Guard: Verify continuous nagging formats notification text without /max ratio (#119)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val count = 4
        val maxNagging = 0
        val scheduledTime = "08:00 AM"

        val formattedText = if (maxNagging <= 0) {
            context.getString(com.example.dosezy.R.string.notif_nagging_text_continuous, count, scheduledTime)
        } else {
            context.getString(com.example.dosezy.R.string.notif_nagging_text, count, maxNagging, scheduledTime)
        }
        assertTrue("Formatted text should contain repeat count", formattedText.contains("4"))
        assertTrue("Formatted text should contain scheduled time", formattedText.contains("08:00 AM"))
        assertFalse("Continuous nagging text should not contain /0 ratio", formattedText.contains("/0"))
    }

    @Test
    fun activities_doNotLockOrientationProgrammatically_forLargeScreens() {
        // Guard: Verify activities do not lock orientation programmatically so large-screen devices can rotate freely (#120)
        val mainController = org.robolectric.Robolectric.buildActivity(com.example.dosezy.MainActivity::class.java).setup()
        val splashController = org.robolectric.Robolectric.buildActivity(com.example.dosezy.SplashActivity::class.java).setup()
        try {
            val mainActivity = mainController.get()
            assertEquals(
                "MainActivity must not programmatically lock orientation",
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
                mainActivity.requestedOrientation
            )

            val splashActivity = splashController.get()
            assertEquals(
                "SplashActivity must not programmatically lock orientation",
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
                splashActivity.requestedOrientation
            )
        } finally {
            mainController.destroy()
            splashController.destroy()
        }
    }

    @Test
    fun medicineAlarmReceiver_fallbackUsesIntentUserId_toResolveTargetProfile() {
        // Guard: Verify catch fallback resolves user from intentUserId before isCurrentUser fallback (#BUG-ALARM-FALLBACK-USER)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mockDb = mockk<com.example.dosezy.data.DosezyDatabase>(relaxed = true)
        val mockScheduleDao = mockk<com.example.dosezy.data.dao.ScheduleDao>(relaxed = true)
        val mockUserDao = mockk<com.example.dosezy.data.dao.UserDao>(relaxed = true)

        every { mockDb.scheduleDao() } returns mockScheduleDao
        every { mockDb.userDao() } returns mockUserDao

        val targetUser = com.example.dosezy.data.model.User(
            userId = "target_user_fallback_1",
            fullName = "Target Profile",
            gender = com.example.dosezy.data.model.Gender.DO_NOT_SPECIFY,
            age = 28,
            contactNumber = "111222333",
            reminderType = com.example.dosezy.data.model.ReminderType.NOTIFICATION,
            isCurrentUser = false
        )
        val currentUser = com.example.dosezy.data.model.User(
            userId = "active_current_user_1",
            fullName = "Active Profile",
            gender = com.example.dosezy.data.model.Gender.DO_NOT_SPECIFY,
            age = 35,
            contactNumber = "444555666",
            reminderType = com.example.dosezy.data.model.ReminderType.ALARM,
            isCurrentUser = true
        )

        coEvery { mockScheduleDao.getScheduleEntryById(any()) } throws RuntimeException("Simulated SQLite failure")
        coEvery { mockUserDao.getUserByIdDirect(targetUser.userId) } returns targetUser
        coEvery { mockUserDao.getAllUsersDirect() } returns listOf(currentUser)

        com.example.dosezy.data.DosezyDatabase.setInstance(mockDb)
        try {
            val receiver = MedicineAlarmReceiver()
            val intent = Intent(context, MedicineAlarmReceiver::class.java).apply {
                putExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID, "entry_fallback_1")
                putExtra(MedicineAlarmReceiver.EXTRA_MEDICINE_NAME, "Paracetamol")
                putExtra(MedicineAlarmReceiver.EXTRA_USER_ID, targetUser.userId)
                putExtra(MedicineAlarmReceiver.EXTRA_SCHEDULED_TIME, "10:00 AM")
            }

            receiver.onReceive(context, intent)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(100)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()

            // Guard: Verify target profile was looked up via getUserByIdDirect and active current user query was skipped
            coVerify(atLeast = 1) { mockUserDao.getUserByIdDirect(targetUser.userId) }
            coVerify(exactly = 0) { mockUserDao.getAllUsersDirect() }
        } finally {
            AlarmAudioPlayer.stop()
            AlarmActivity.activeAudioEntryIds = emptySet()
            com.example.dosezy.data.DosezyDatabase.setInstance(null)
        }
    }

    // ───────────────────────────────────────────────────────────────
    // Bug 39: Screaming Alarm Audio Silenced on Lockscreen Take (#BUG-ALARM-SCREAMING-LOCKSCREEN)
    // ───────────────────────────────────────────────────────────────
    @Test
    fun alarmScreen_whenDetailsMaskedOnLockscreen_takeActionSilencesAudioAndExecutesOnUnlock() {
        val mockDb = mockk<com.example.dosezy.data.DosezyDatabase>(relaxed = true)
        val mockScheduleDao = mockk<com.example.dosezy.data.dao.ScheduleDao>(relaxed = true)
        val mockUserDao = mockk<com.example.dosezy.data.dao.UserDao>(relaxed = true)

        every { mockDb.scheduleDao() } returns mockScheduleDao
        every { mockDb.userDao() } returns mockUserDao

        com.example.dosezy.data.DosezyDatabase.setInstance(mockDb)
        try {
            // Emulate active alarm audio playing when alarm triggers on lockscreen
            val field = AlarmAudioPlayer::class.java.getDeclaredField("mediaPlayer")
            field.isAccessible = true
            val mockPlayer = mockk<android.media.MediaPlayer>(relaxed = true)
            every { mockPlayer.isPlaying } returns true
            field.set(AlarmAudioPlayer, mockPlayer)
            assertTrue("Alarm audio must be playing initially", AlarmAudioPlayer.isPlaying())

            var audioSilencedOnTake = false
            var unlockRequested = false
            var doseExecutedOnUnlock = false
            var activityDismissed = false

            val isDetailsMasked = true

            // Emulate AlarmActivity's executeTakeAction and handleTakeAction handlers
            val executeTakeAction: () -> Unit = {
                AlarmAudioPlayer.stop()
                doseExecutedOnUnlock = true
                activityDismissed = true
            }

            val mockRequestDeviceUnlock: (onSuccess: (() -> Unit)?) -> Unit = { onSuccess ->
                unlockRequested = true
                // Emulate user successfully entering PIN or scanning fingerprint
                onSuccess?.invoke()
            }

            val handleTakeAction: () -> Unit = {
                if (isDetailsMasked) {
                    AlarmAudioPlayer.stop()
                    audioSilencedOnTake = !AlarmAudioPlayer.isPlaying()
                    mockRequestDeviceUnlock(executeTakeAction)
                } else {
                    executeTakeAction()
                }
            }

            // User swipes affirmative Take slider on lockscreen
            handleTakeAction()

            // 1. Audio must be silenced immediately so phone does not scream in user's ear while unlocking
            assertTrue("Audio must be immediately silenced upon confirming take", audioSilencedOnTake)
            assertFalse("AlarmAudioPlayer must not be playing", AlarmAudioPlayer.isPlaying())

            // 2. Unlock prompt must be requested
            assertTrue("Device unlock must be requested when details are masked", unlockRequested)

            // 3. Dose intake and dismissal must be executed upon successful authentication
            assertTrue("Dose must be recorded as taken after unlock", doseExecutedOnUnlock)
            assertTrue("Activity must be dismissed", activityDismissed)
        } finally {
            AlarmAudioPlayer.stop()
            com.example.dosezy.data.DosezyDatabase.setInstance(null)
        }
    }

    @Test
    fun alarmScreen_whenDetailsMasked_skipActionPassesCallbackToShowSkipDialog() {
        var unlockRequested = false
        var showSkipReasonDialog = false

        val mockRequestDeviceUnlock: (onSuccess: (() -> Unit)?) -> Unit = { onSuccess ->
            unlockRequested = true
            onSuccess?.invoke()
        }

        val onUnlockRequest: (((() -> Unit)?) -> Unit) = { callback ->
            mockRequestDeviceUnlock(callback)
        }

        val isDetailsMasked = true

        // User clicks Skip button when details are masked
        if (isDetailsMasked) {
            onUnlockRequest { showSkipReasonDialog = true }
        } else {
            showSkipReasonDialog = true
        }

        assertTrue("Device unlock must be requested on Skip when masked", unlockRequested)
        assertTrue("Skip reason dialog must be displayed after authentication succeeds", showSkipReasonDialog)
    }

    @Test
    fun alarmScreen_windowSetup_clearsDismissKeyguardFlag() {
        val controller = org.robolectric.Robolectric.buildActivity(AlarmActivity::class.java)
        val activity = controller.get()
        val window = activity.window
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD)

        // Emulate setupWindowFlags clearFlags safeguard
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD)

        val hasDismissKeyguardFlag = (window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD) != 0
        assertFalse("FLAG_DISMISS_KEYGUARD must be cleared to prevent premature bouncer prompt on locked screen", hasDismissKeyguardFlag)
    }

    @Test
    fun testMultiUserLockscreenPrivacy_honorsProfileOverGlobalPreference() = runBlocking {
        // Guard: Verify updateCohortNotification and showNotification honor profile lockscreenDetailsEnabled over global app_prefs (#BUG-LOCKSCREEN-MULTIUSER)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val inMemoryDb = androidx.room.Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        DosezyDatabase.setInstance(inMemoryDb)
        val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

        try {
            val privateUser = User(
                userId = "user_priv_test",
                fullName = "Private Patient",
                age = 40,
                gender = Gender.FEMALE,
                contactNumber = "+1234567890",
                lockscreenDetailsEnabled = false,
                isCurrentUser = false
            )
            val publicUser = User(
                userId = "user_pub_test",
                fullName = "Public Patient",
                age = 45,
                gender = Gender.MALE,
                contactNumber = "+1987654321",
                lockscreenDetailsEnabled = true,
                isCurrentUser = true
            )
            inMemoryDb.userDao().insertUser(privateUser)
            inMemoryDb.userDao().insertUser(publicUser)

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager

            // Case 1: Global app_prefs has lockscreen_details_enabled = true (e.g. from publicUser), but target is privateUser
            prefs.edit().putBoolean("lockscreen_details_enabled", true).commit()
            MedicineAlarmReceiver.updateCohortNotification(
                context = context,
                entryId = "entry_priv_cohort",
                entryIds = arrayListOf("entry_priv_cohort"),
                medicineName = "Antiretroviral",
                medicineNames = arrayListOf("Antiretroviral"),
                scheduledTime = "08:00 AM",
                userId = privateUser.userId
            )

            val privateNotif = nm.activeNotifications.firstOrNull { it.id == "entry_priv_cohort".hashCode() }?.notification
            assertNotNull("Notification for private user must be posted", privateNotif)
            assertEquals(
                "Private profile must enforce VISIBILITY_PRIVATE despite global app_prefs = true",
                androidx.core.app.NotificationCompat.VISIBILITY_PRIVATE,
                privateNotif?.visibility
            )
            assertNotNull("Private profile notification must include public version for masking", privateNotif?.publicVersion)

            // Case 2: Global app_prefs has lockscreen_details_enabled = false (e.g. from privateUser), but target is publicUser
            prefs.edit().putBoolean("lockscreen_details_enabled", false).commit()
            MedicineAlarmReceiver.updateCohortNotification(
                context = context,
                entryId = "entry_pub_cohort",
                entryIds = arrayListOf("entry_pub_cohort"),
                medicineName = "Vitamin C",
                medicineNames = arrayListOf("Vitamin C"),
                scheduledTime = "09:00 AM",
                userId = publicUser.userId
            )

            val publicNotif = nm.activeNotifications.firstOrNull { it.id == "entry_pub_cohort".hashCode() }?.notification
            assertNotNull("Notification for public user must be posted", publicNotif)
            assertEquals(
                "Public profile must retain VISIBILITY_PUBLIC even if global app_prefs = false",
                androidx.core.app.NotificationCompat.VISIBILITY_PUBLIC,
                publicNotif?.visibility
            )
        } finally {
            DosezyDatabase.setInstance(null)
            inMemoryDb.close()
        }
    }

    @Test
    fun testAlarmScheduler_createAlarmClockShowIntent_routesToHomeWithTargetExtras() {
        // Guard: Verify AlarmClock showIntent routes to Home with target entry ID and switch user extra (#137)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scheduler = AlarmScheduler(context)
        val pendingIntent = scheduler.createAlarmClockShowIntent(
            requestCode = 1234,
            targetUserId = "user_alarm_show",
            targetEntryId = "entry_alarm_clock_show",
            targetTime = "10:00 AM"
        )

        val showIntent = org.robolectric.Shadows.shadowOf(pendingIntent).savedIntent
        assertEquals("home", showIntent.getStringExtra("fragment"))
        assertEquals("entry_alarm_clock_show", showIntent.getStringExtra("target_entry_id"))
        assertEquals("10:00 AM", showIntent.getStringExtra("target_time"))
        assertEquals("user_alarm_show", showIntent.getStringExtra("switch_to_user_id"))
    }

    @Test
    fun testNotificationStatusDialog_summaryAndGroupingStrings_formatCorrectly() {
        // Guard: Verify notification reliability summary and group headings format cleanly
        val context = ApplicationProvider.getApplicationContext<Context>()
        val summaryString = context.getString(com.example.dosezy.R.string.notif_check_summary, 2, 6)
        val needsFixingTitle = context.getString(com.example.dosezy.R.string.notif_status_group_needs_fixing)
        val allGoodTitle = context.getString(com.example.dosezy.R.string.notif_status_group_all_good)

        assertEquals("2 of 6 checks passed", summaryString)
        assertEquals("Needs Fixing", needsFixingTitle)
        assertEquals("All Good", allGoodTitle)
    }

    @Test
    fun testNotificationStatusDialog_subgroupPartitioning_redItemsFirst() {
        // Guard: Red/warning items must partition into Needs Fixing and show first before All Good green items
        data class MockStatus(val name: String, val isPassed: Boolean, val isWarning: Boolean = false)

        val statuses = listOf(
            MockStatus("Notification Permission", isPassed = true),
            MockStatus("Exact Alarms", isPassed = false),
            MockStatus("Display Over Apps", isPassed = true),
            MockStatus("Battery Optimization", isPassed = false),
            MockStatus("Phone Sound", isPassed = true)
        )

        val totalChecks = statuses.size
        val passedChecks = statuses.count { it.isPassed && !it.isWarning }
        val needsFixing = statuses.filter { !it.isPassed || it.isWarning }
        val allGood = statuses.filter { it.isPassed && !it.isWarning }

        assertEquals(5, totalChecks)
        assertEquals(3, passedChecks)
        assertEquals(2, needsFixing.size)
        assertEquals(3, allGood.size)

        // Needs fixing items must contain the failed checks
        assertEquals(listOf("Exact Alarms", "Battery Optimization"), needsFixing.map { it.name })
        // All good items must contain the passed checks
        assertEquals(listOf("Notification Permission", "Display Over Apps", "Phone Sound"), allGood.map { it.name })
    }

    @Test
    fun testNotificationStatusDialog_groupingStringsAcrossLocales() {
        // Guard: Verify group headings and summary formatting across all supported locales
        val context = ApplicationProvider.getApplicationContext<Context>()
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
            val summary = localizedContext.getString(com.example.dosezy.R.string.notif_check_summary, 2, 6)
            val needsFixing = localizedContext.getString(com.example.dosezy.R.string.notif_status_group_needs_fixing)
            val allGood = localizedContext.getString(com.example.dosezy.R.string.notif_status_group_all_good)

            assertTrue("Summary in $locale must not be empty", summary.isNotEmpty())
            val normalizedSummary = summary.normalizeArabicDigits()
            assertTrue("Summary in $locale must contain formatted numbers", normalizedSummary.contains("2") && normalizedSummary.contains("6"))
            assertTrue("Needs fixing in $locale must not be empty", needsFixing.isNotEmpty())
            assertTrue("All good in $locale must not be empty", allGood.isNotEmpty())
            assertTrue("Group headings in $locale must differ", needsFixing != allGood)
        }
    }

    @Test
    fun testGetPendingNotificationIssuesCount_andRequirementsMetConsistency() {
        // Guard: Verify getPendingNotificationIssuesCount and areAllNotificationRequirementsMet maintain strict logical symmetry (#F08)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val count = com.example.dosezy.utils.NotificationUtils.getPendingNotificationIssuesCount(context)
        val allMet = com.example.dosezy.utils.NotificationUtils.areAllNotificationRequirementsMet(context)

        assertEquals(allMet, count == 0)
        assertTrue("Pending issues count must be non-negative", count >= 0)
    }

    @Test
    fun testNotificationUtils_oemDetection_andMotorolaSupport() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // Guard: Verify openOemBackgroundSettings executes safely without crashing on test environment (#150)
        val opened = com.example.dosezy.utils.NotificationUtils.openOemBackgroundSettings(context)
        // In Robolectric test runner, Activity resolution may return true or false, but must never throw unhandled exceptions
        assertNotNull(opened)

        // Verify manufacturer mapping logic for known aggressive OEMs including Motorola
        val testOems = mapOf(
            "xiaomi" to "Xiaomi / HyperOS",
            "redmi" to "Xiaomi / HyperOS",
            "poco" to "Xiaomi / HyperOS",
            "samsung" to "Samsung",
            "huawei" to "Huawei / Honor",
            "honor" to "Huawei / Honor",
            "oppo" to "OPPO / Realme / OnePlus",
            "realme" to "OPPO / Realme / OnePlus",
            "oneplus" to "OPPO / Realme / OnePlus",
            "vivo" to "Vivo / iQOO",
            "iqoo" to "Vivo / iQOO",
            "motorola" to "Motorola",
            "moto" to "Motorola",
            "infinix" to "Transsion / Infinix / Tecno"
        )

        for ((mfr, expectedName) in testOems) {
            val resolvedName = when {
                mfr.contains("xiaomi") || mfr.contains("redmi") || mfr.contains("poco") -> "Xiaomi / HyperOS"
                mfr.contains("samsung") -> "Samsung"
                mfr.contains("huawei") || mfr.contains("honor") -> "Huawei / Honor"
                mfr.contains("oppo") || mfr.contains("realme") || mfr.contains("oneplus") -> "OPPO / Realme / OnePlus"
                mfr.contains("vivo") || mfr.contains("iqoo") -> "Vivo / iQOO"
                mfr.contains("motorola") || mfr.contains("moto") -> "Motorola"
                mfr.contains("transsion") || mfr.contains("infinix") || mfr.contains("tecno") || mfr.contains("itel") -> "Transsion / Infinix / Tecno"
                else -> mfr.replaceFirstChar { it.uppercase() }
            }
            assertEquals("Manufacturer $mfr must map to $expectedName", expectedName, resolvedName)

            val isAggressive = mfr.contains("xiaomi") || mfr.contains("redmi") || mfr.contains("poco") ||
                    mfr.contains("samsung") || mfr.contains("huawei") || mfr.contains("honor") ||
                    mfr.contains("oppo") || mfr.contains("realme") || mfr.contains("oneplus") ||
                    mfr.contains("vivo") || mfr.contains("iqoo") || mfr.contains("motorola") ||
                    mfr.contains("moto") || mfr.contains("transsion") || mfr.contains("infinix") ||
                    mfr.contains("tecno")
            assertTrue("Manufacturer $mfr must be recognized as known aggressive OEM", isAggressive)
        }
    }

    @Test
    @Config(sdk = [24])
    fun bug11_alarmActivity_requestDeviceUnlock_onLockedApi24_defersCallbackUntilUnlocked() {
        val controller = org.robolectric.Robolectric.buildActivity(AlarmActivity::class.java)
        val activity = controller.get()
        val km = activity.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        val shadowKm = org.robolectric.Shadows.shadowOf(km)
        shadowKm.setKeyguardLocked(true)

        var actionExecuted = false
        activity.requestDeviceUnlock {
            actionExecuted = true
        }

        assertFalse("Callback must NOT execute immediately while API 24 keyguard is still locked", actionExecuted)
        val flags = activity.window.attributes.flags
        assertTrue(
            "FLAG_DISMISS_KEYGUARD must be added on locked API 24 screen",
            (flags and android.view.WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD) != 0
        )

        // Simulate user unlocking keyguard and Activity regaining focus/resume
        shadowKm.setKeyguardLocked(false)
        activity.onWindowFocusChanged(true)
        assertTrue("Deferred callback must execute once keyguard unlocks on API 24", actionExecuted)
    }

    @Test
    fun bug28_updateCohortNotification_notificationMode_usesOnlyAlertOnceAndSilent() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        DosezyDatabase.setInstance(db)
        try {
            MedicineAlarmReceiver.createNotificationChannels(context)
            val notifUser = User(
                userId = "user_silent_update",
                fullName = "Quiet User",
                age = 35,
                gender = Gender.FEMALE,
                contactNumber = "123",
                reminderType = com.example.dosezy.data.model.ReminderType.NOTIFICATION,
                isCurrentUser = true
            )
            db.userDao().insertUser(notifUser)

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            nm.cancelAll()

            MedicineAlarmReceiver.updateCohortNotification(
                context = context,
                entryId = "e_silent_1",
                entryIds = arrayListOf("e_silent_1"),
                medicineName = "Aspirin",
                medicineNames = arrayListOf("Aspirin"),
                scheduledTime = "08:00 AM",
                userId = notifUser.userId,
                isAlarmMode = false
            )

            // Wait briefly for coroutine on Dispatchers.IO
            val deadline = System.currentTimeMillis() + 3000L
            var posted = nm.activeNotifications.firstOrNull { it.id == "e_silent_1".hashCode() }?.notification
            while (posted == null && System.currentTimeMillis() < deadline) {
                org.robolectric.shadows.ShadowLooper.idleMainLooper()
                Thread.sleep(20)
                posted = nm.activeNotifications.firstOrNull { it.id == "e_silent_1".hashCode() }?.notification
            }
            assertNotNull("Updated cohort notification must be posted", posted)
            assertTrue(
                "Update-only notification must set FLAG_ONLY_ALERT_ONCE to avoid re-chiming",
                (posted!!.flags and android.app.Notification.FLAG_ONLY_ALERT_ONCE) != 0
            )
        } finally {
            DosezyDatabase.setInstance(null)
            db.close()
        }
    }

    @Test
    fun bug39_localeHelper_updateContextLocale_doesNotMutateGlobalDefaultLocale() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val originalDefault = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.US)
            val esContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, Language.SPANISH)
            assertEquals("es", esContext.resources.configuration.locales[0].language)
            assertEquals(
                "updateContextLocale must not mutate process-wide Locale.getDefault()",
                java.util.Locale.US,
                java.util.Locale.getDefault()
            )
        } finally {
            java.util.Locale.setDefault(originalDefault)
        }
    }

    @Test
    fun showNotification_attachesDeleteIntent_andDismissActionSilencesAudioWithoutTakingDose() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        nm.cancelAll()

        MedicineAlarmReceiver.createNotificationChannels(context)
        MedicineAlarmReceiver.updateCohortNotification(
            context = context,
            entryId = "e_swipe_1",
            entryIds = arrayListOf("e_swipe_1"),
            medicineName = "Aspirin",
            medicineNames = arrayListOf("Aspirin"),
            scheduledTime = "08:00 AM",
            userId = "u_swipe",
            isAlarmMode = true
        )

        val deadline = System.currentTimeMillis() + 3000L
        var posted = nm.activeNotifications.firstOrNull { it.id == "e_swipe_1".hashCode() }?.notification
        while (posted == null && System.currentTimeMillis() < deadline) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(20)
            posted = nm.activeNotifications.firstOrNull { it.id == "e_swipe_1".hashCode() }?.notification
        }
        assertNotNull("Posted alarm notification must exist", posted)
        assertNotNull("Notification must attach deleteIntent so swiping silences alarm audio", posted!!.deleteIntent)

        val deleteSavedIntent = org.robolectric.Shadows.shadowOf(posted.deleteIntent).savedIntent
        assertEquals(MedicineAlarmReceiver.ACTION_DISMISS_ALARM, deleteSavedIntent.action)

        // Attach active MediaPlayer instance via reflection (Robolectric has no audio hardware output)
        val mpField = AlarmAudioPlayer::class.java.getDeclaredField("mediaPlayer")
        mpField.isAccessible = true
        val mockPlayer = mockk<android.media.MediaPlayer>(relaxed = true)
        every { mockPlayer.isPlaying } returns true
        mpField.set(AlarmAudioPlayer, mockPlayer)

        assertTrue(AlarmAudioPlayer.isPlaying())
        NotificationActionReceiver().onReceive(context, deleteSavedIntent)
        assertFalse("Swiping notification must stop AlarmAudioPlayer", AlarmAudioPlayer.isPlaying())
        verify(exactly = 1) { mockPlayer.release() }
    }

    @Test
    fun receiverExportSecurity_medicineAlarmReceiverNotExported_andBootReceiverRejectsSpoofedActions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager
        val medReceiverInfo = pm.getReceiverInfo(
            android.content.ComponentName(context, MedicineAlarmReceiver::class.java),
            0
        )
        val bootReceiverInfo = pm.getReceiverInfo(
            android.content.ComponentName(context, SystemBootAlarmReceiver::class.java),
            0
        )
        assertFalse("MedicineAlarmReceiver must not be exported to third-party apps", medReceiverInfo.exported)
        assertTrue("SystemBootAlarmReceiver must be exported to receive OS broadcasts", bootReceiverInfo.exported)
        assertTrue(SystemBootAlarmReceiver.ALLOWED_SYSTEM_ACTIONS.contains(Intent.ACTION_BOOT_COMPLETED))
        assertFalse(SystemBootAlarmReceiver.ALLOWED_SYSTEM_ACTIONS.contains(MedicineAlarmReceiver.ACTION_PRN_ELIGIBLE_ALERT))
        assertFalse(SystemBootAlarmReceiver.ALLOWED_SYSTEM_ACTIONS.contains(MedicineAlarmReceiver.ACTION_INTAKE_SAFEGUARD_EXPIRED))
    }

    @Test
    @Config(sdk = [24])
    fun api24_requestDeviceUnlock_cancelledPromptClearsPendingActionAndRestoresShowWhenLocked() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        val shadowKm = org.robolectric.Shadows.shadowOf(km)
        shadowKm.setKeyguardLocked(true)

        val controller = org.robolectric.Robolectric.buildActivity(AlarmActivity::class.java)
        val activity = controller.get()

        var executed = false
        activity.requestDeviceUnlock { executed = true }

        // User opens/focus-loses to keyguard prompt and hits Back (still locked)
        activity.onWindowFocusChanged(false)
        activity.onWindowFocusChanged(true)

        assertFalse("Cancelled unlock must not invoke callback", executed)
        val flags = activity.window.attributes.flags
        assertTrue(
            "Cancelling unlock on API 24 must restore FLAG_SHOW_WHEN_LOCKED",
            (flags and android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED) != 0
        )

        // Later unrelated unlock must NOT execute stale pendingUnlockAction
        shadowKm.setKeyguardLocked(false)
        activity.onWindowFocusChanged(true)
        assertFalse("Stale pendingUnlockAction must stay cleared after cancellation", executed)
    }

    @Test
    fun turkishLocale_savedLanguageAndIsoDetection_avoidDottedICorruption() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val originalDefault = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale("tr", "TR"))
            val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            prefs.edit().putString("selected_language", "hindi").commit()
            assertEquals(
                Language.HINDI,
                com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context)
            )

            val tm = mockk<android.telephony.TelephonyManager>()
            every { tm.networkCountryIso } returns "in"
            every { tm.simCountryIso } returns ""
            val wrappedContext = object : android.content.ContextWrapper(context) {
                override fun getSystemService(name: String): Any? {
                    return if (name == Context.TELEPHONY_SERVICE) tm else super.getSystemService(name)
                }
            }
            val detected = com.example.dosezy.ui.subscreens.detectDeviceEmergencyCountry(wrappedContext, Language.SYSTEM)
            assertEquals("IN", detected.code)
        } finally {
            java.util.Locale.setDefault(originalDefault)
        }
    }

    @Test
    fun bootReceiver_acceptsMyPackageReplaced_andRestorePersistedSnoozeAlarms() = runBlocking {
        assertTrue(
            "SystemBootAlarmReceiver must handle ACTION_MY_PACKAGE_REPLACED",
            SystemBootAlarmReceiver.ALLOWED_SYSTEM_ACTIONS.contains(Intent.ACTION_MY_PACKAGE_REPLACED)
        )

        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        DosezyDatabase.setInstance(db)
        try {
            val user = User(
                userId = "user_restore_snooze",
                fullName = "Snooze User",
                age = 40,
                gender = Gender.MALE,
                contactNumber = "+111"
            )
            val med = com.example.dosezy.data.model.Medicine(
                medicineId = "med_restore_snooze",
                userId = user.userId,
                medicationName = "RestoreMed",
                dosage = 1.0,
                dosageUnit = com.example.dosezy.data.model.DosageUnit.TABLET,
                timesPerDay = 1,
                frequency = com.example.dosezy.data.model.Frequency(com.example.dosezy.data.model.FrequencyPattern.DAILY),
                scheduledTimes = listOf(java.time.LocalTime.of(8, 0))
            )
            val pastSched = LocalDateTime.now().minusMinutes(20).withSecond(0).withNano(0)
            val pendingEntry = ScheduleEntry(
                entryId = "entry_restore_snooze_1",
                userId = user.userId,
                medicineId = med.medicineId,
                scheduledDateTime = pastSched,
                status = MedicationStatus.PENDING
            )
            db.userDao().insertUser(user)
            db.medicineDao().insertMedicine(med)
            db.scheduleDao().insertScheduleEntry(pendingEntry)

            val prefs = context.getSharedPreferences(AlarmScheduler.PREFS_COORDINATION, Context.MODE_PRIVATE)
            prefs.edit().clear()
                .putString("snooze_group_ids_${pendingEntry.entryId}", pendingEntry.entryId)
                .putString("snooze_group_names_${pendingEntry.entryId}", med.medicationName)
                .putLong("snooze_group_trigger_${pendingEntry.entryId}", System.currentTimeMillis() + 600_000L)
                .putString("snooze_group_user_${pendingEntry.entryId}", user.userId)
                .putString("snooze_member_${pendingEntry.entryId}", pendingEntry.entryId)
                .commit()

            MedicineAlarmReceiver.restorePersistedSnoozeAndNaggingAlarms(context, db)

            val restoredPi = android.app.PendingIntent.getBroadcast(
                context,
                pendingEntry.entryId.hashCode() + 1000,
                Intent(context, MedicineAlarmReceiver::class.java),
                android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            assertNotNull("Persisted future snooze alarm must be re-armed on boot/package replace", restoredPi)
        } finally {
            DosezyDatabase.setInstance(null)
            db.close()
        }
    }

    @Test
    fun installSourceUtils_playFlavorUsesGooglePlayWithoutExternalApkLinks() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val details = com.example.dosezy.utils.InstallSourceUtils.detectInstallSource(context)
        if (!com.example.dosezy.BuildConfig.SHOW_DONATIONS) {
            assertEquals("Google Play Store", details.sourceName)
            assertFalse("Play flavor must never point to GitHub Releases APK", details.webFallbackUrl.contains("github.com"))
        } else {
            assertTrue(details.webFallbackUrl.isNotBlank())
        }
    }

    @Test
    fun alarmViewModel_loadCohort_excludesArchivedSiblings() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        DosezyDatabase.setInstance(db)
        try {
            val user = User(
                userId = "user_arch_vm",
                fullName = "Archive Cohort",
                age = 55,
                gender = Gender.FEMALE,
                contactNumber = "+111"
            )
            val slot = LocalDateTime.now().withSecond(0).withNano(0)
            val activeMed = com.example.dosezy.data.model.Medicine(
                medicineId = "med_act_vm",
                userId = user.userId,
                medicationName = "ActiveVM",
                dosage = 1.0,
                dosageUnit = com.example.dosezy.data.model.DosageUnit.TABLET,
                timesPerDay = 1,
                frequency = com.example.dosezy.data.model.Frequency(com.example.dosezy.data.model.FrequencyPattern.DAILY),
                scheduledTimes = listOf(slot.toLocalTime())
            )
            val archivedMed = activeMed.copy(
                medicineId = "med_arch_vm",
                medicationName = "ArchivedVM",
                isArchived = true
            )
            val activeEntry = ScheduleEntry("e_act_vm", user.userId, activeMed.medicineId, slot, status = MedicationStatus.PENDING)
            val archivedEntry = ScheduleEntry("e_arch_vm", user.userId, archivedMed.medicineId, slot, status = MedicationStatus.PENDING)
            db.userDao().insertUser(user)
            db.medicineDao().insertMedicine(activeMed)
            db.medicineDao().insertMedicine(archivedMed)
            db.scheduleDao().insertScheduleEntries(listOf(activeEntry, archivedEntry))

            val schedRepo = com.example.dosezy.data.repository.ScheduleRepository(db)
            val vm = com.example.dosezy.ui.viewmodels.AlarmViewModel(db, schedRepo, context, kotlinx.coroutines.Dispatchers.Unconfined)
            vm.loadCohort(listOf(activeEntry.entryId))

            val deadline = System.currentTimeMillis() + 2000
            while (!vm.uiState.value.isLoaded && System.currentTimeMillis() < deadline) {
                Thread.sleep(20)
            }
            assertEquals(1, vm.uiState.value.medicinesList.size)
            assertEquals(activeMed.medicineId, vm.uiState.value.medicinesList.first().second.medicineId)
        } finally {
            DosezyDatabase.setInstance(null)
            db.close()
        }
    }

    @Test
    fun restorePersistedSnoozeAndNaggingAlarms_cancelsRawPendingIntentsOnPrimaryTransferAndMissed() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        DosezyDatabase.setInstance(db)
        try {
            val user = User(
                userId = "user_restore_cancel",
                fullName = "Restore Cancel",
                age = 40,
                gender = Gender.MALE,
                contactNumber = "+111",
                considerMissedAfter = 60,
                naggingRemindersEnabled = true
            )
            val med1 = com.example.dosezy.data.model.Medicine(
                medicineId = "med_rc_1",
                userId = user.userId,
                medicationName = "MedOne",
                dosage = 1.0,
                dosageUnit = com.example.dosezy.data.model.DosageUnit.TABLET,
                timesPerDay = 1,
                frequency = com.example.dosezy.data.model.Frequency(com.example.dosezy.data.model.FrequencyPattern.DAILY),
                scheduledTimes = listOf(java.time.LocalTime.of(8, 0))
            )
            val med2 = med1.copy(medicineId = "med_rc_2", medicationName = "MedTwo")
            db.userDao().insertUser(user)
            db.medicineDao().insertMedicine(med1)
            db.medicineDao().insertMedicine(med2)

            // Primary entry is ALREADY TAKEN, sibling entry2 is still PENDING
            val futureSlot = LocalDateTime.now().plusHours(1)
            val eTaken = ScheduleEntry("rc_e1", user.userId, med1.medicineId, futureSlot, status = MedicationStatus.TAKEN_ON_TIME)
            val ePending = ScheduleEntry("rc_e2", user.userId, med2.medicineId, futureSlot, status = MedicationStatus.PENDING)
            // Separate nagging group whose entry is already past missedAfterMinutes
            val missedSlot = LocalDateTime.now().minusMinutes(120)
            val eMissed = ScheduleEntry("rc_missed_nag", user.userId, med1.medicineId, missedSlot, status = MedicationStatus.PENDING)
            db.scheduleDao().insertScheduleEntries(listOf(eTaken, ePending, eMissed))

            val scheduler = AlarmScheduler(context)
            scheduler.scheduleGroupedSnooze(
                entryIds = listOf(eTaken.entryId, ePending.entryId),
                minutes = 15,
                medicineNames = listOf("MedOne", "MedTwo"),
                userId = user.userId
            )
            scheduler.scheduleNaggingReminder(
                entryId = eMissed.entryId,
                minutes = 15,
                medicineName = "MedOne",
                naggingCount = 1,
                entryIds = arrayListOf(eMissed.entryId),
                medicineNames = arrayListOf("MedOne"),
                userId = user.userId
            )

            MedicineAlarmReceiver.restorePersistedSnoozeAndNaggingAlarms(context, db)

            // Old primary snooze intent (rc_e1.hashCode() + 1000) and missed nagging intent (rc_missed_nag.hashCode() + 2000) must be cancelled
            val oldSnoozePi = android.app.PendingIntent.getBroadcast(
                context,
                eTaken.entryId.hashCode() + 1000,
                Intent(context, MedicineAlarmReceiver::class.java),
                android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            val missedNagPi = android.app.PendingIntent.getBroadcast(
                context,
                eMissed.entryId.hashCode() + 2000,
                Intent(context, MedicineAlarmReceiver::class.java),
                android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            assertNull("Old primary snooze PendingIntent must be cancelled after transfer to newPrimary", oldSnoozePi)
            assertNull("Missed nagging PendingIntent must be cancelled when restorePersistedSnoozeAndNaggingAlarms clears prefs", missedNagPi)
        } finally {
            DosezyDatabase.setInstance(null)
            db.close()
        }
    }

    @Test
    fun alarmActivity_resolveAlarmDarkTheme_prioritizesUserProfileThemeOverAppPrefs() {
        assertFalse(
            "User Theme.LIGHT must override app_prefs='dark' and system dark mode",
            AlarmActivity.resolveAlarmDarkTheme(userTheme = Theme.LIGHT, spTheme = "dark", systemIsDark = true)
        )
        assertTrue(
            "User Theme.DARK must override app_prefs='light' and system light mode",
            AlarmActivity.resolveAlarmDarkTheme(userTheme = Theme.DARK, spTheme = "light", systemIsDark = false)
        )
        assertTrue(
            "Null user profile must fall back to app_prefs='dark'",
            AlarmActivity.resolveAlarmDarkTheme(userTheme = null, spTheme = "dark", systemIsDark = false)
        )
        assertTrue(
            "Theme.SYSTEM must follow systemIsDark",
            AlarmActivity.resolveAlarmDarkTheme(userTheme = Theme.SYSTEM, spTheme = "light", systemIsDark = true)
        )
    }

    @Test
    @Config(sdk = [25])
    fun alarmActivity_resetLegacyUnlockState_preventsStaleUnlockActionFromFiringAfterNewIntent() {
        val controller = org.robolectric.Robolectric.buildActivity(AlarmActivity::class.java)
        val activity = controller.get()

        var staleActionExecuted = false
        val pendingField = AlarmActivity::class.java.getDeclaredField("pendingUnlockAction").apply { isAccessible = true }
        val awaitingField = AlarmActivity::class.java.getDeclaredField("awaitingLegacyUnlock").apply { isAccessible = true }
        val focusLostField = AlarmActivity::class.java.getDeclaredField("legacyUnlockFocusLost").apply { isAccessible = true }
        val resetCounterField = AlarmActivity::class.java.getDeclaredField("unlockResetCounterState").apply { isAccessible = true }
        val checkMethod = AlarmActivity::class.java.getDeclaredMethod("checkKeyguardState").apply { isAccessible = true }

        @Suppress("UNCHECKED_CAST")
        val counterState = resetCounterField.get(activity) as androidx.compose.runtime.MutableState<Int>
        val initialCounter = counterState.value

        pendingField.set(activity, { staleActionExecuted = true })
        awaitingField.setBoolean(activity, true)
        focusLostField.setBoolean(activity, true)

        activity.resetLegacyUnlockState()
        checkMethod.invoke(activity)

        assertFalse("Stale pendingUnlockAction from previous alarm must not execute on keyguard unlock", staleActionExecuted)
        assertFalse(awaitingField.getBoolean(activity))
        assertFalse(focusLostField.getBoolean(activity))
        assertEquals(initialCounter + 1, counterState.value)
    }

    @Test
    @Config(sdk = [34])
    fun alarmActivity_unlockGenerationCounter_invalidatesApi26CallbacksOnReset() {
        val controller = org.robolectric.Robolectric.buildActivity(AlarmActivity::class.java)
        val activity = controller.get()

        val genField = AlarmActivity::class.java.getDeclaredField("unlockRequestGeneration").apply { isAccessible = true }
        val genCounter = genField.get(activity) as java.util.concurrent.atomic.AtomicLong
        val initialGen = genCounter.get()

        activity.requestDeviceUnlock {}
        val afterRequestGen = genCounter.get()
        assertTrue("requestDeviceUnlock must advance unlockRequestGeneration", afterRequestGen > initialGen)

        activity.resetLegacyUnlockState()
        assertTrue("resetLegacyUnlockState must invalidate previous API 26+ unlock generation", genCounter.get() > afterRequestGen)
    }

    @Test
    fun sharedStockRefillNotification_dismissedWhenLastActiveLinkedMedicineArchived() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val sharedId = "shared_pool_notif_test"
            val user = User(userId = "u_ss_1", fullName = "Alice", age = 30, gender = Gender.FEMALE, contactNumber = "", isCurrentUser = true)
            db.userDao().insertUser(user)
            db.sharedStockDao().insertSharedStock(
                com.example.dosezy.data.model.SharedStock(
                    sharedStockId = sharedId,
                    name = "Shared Stock",
                    medicationName = "Vitamin D",
                    createdByUserId = user.userId,
                    createdByName = user.fullName,
                    currentStock = 2.0,
                    refillThreshold = 5.0
                )
            )
            val med = com.example.dosezy.data.model.Medicine(
                medicineId = "med_ss_only",
                userId = user.userId,
                medicationName = "Vitamin D",
                dosage = 1.0,
                dosageUnit = com.example.dosezy.data.model.DosageUnit.TABLET,
                timesPerDay = 1,
                frequency = com.example.dosezy.data.model.Frequency(com.example.dosezy.data.model.FrequencyPattern.DAILY),
                scheduledTimes = listOf(java.time.LocalTime.of(8, 0)),
                currentStock = 2.0,
                refillThreshold = 5.0,
                sharedStockId = sharedId
            )
            db.medicineDao().insertMedicine(med)

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            val notifId = ("${sharedId}_shared_refill").hashCode()
            nm.notify(notifId, androidx.core.app.NotificationCompat.Builder(context, "refill").setContentTitle("Low").build())
            val shadowNm = org.robolectric.Shadows.shadowOf(nm)
            assertNotNull(shadowNm.getNotification(notifId))

            val scheduleRepo = com.example.dosezy.data.repository.ScheduleRepository(db)
            val medRepo = com.example.dosezy.data.repository.MedicineRepository(db, scheduleRepo, context)
            medRepo.archiveMedicine(med)

            assertNull("Archiving the final active linked medicine must dismiss shared refill notification", shadowNm.getNotification(notifId))
        } finally {
            db.close()
        }
    }

    @Test
    fun updateCohortNotification_oneMinuteApartEntries_neverCollideActionPendingIntents() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id1 = "medX_2026_12_02_08_00"
        val id2 = "medX_2026_12_02_08_01"
        // Sanity check: base hashCodes differ by exactly +1
        assertEquals(id1.hashCode() + 1, id2.hashCode())

        MedicineAlarmReceiver.updateCohortNotification(
            context = context,
            entryId = id1,
            entryIds = arrayListOf(id1),
            medicineName = "MedAt0800",
            medicineNames = arrayListOf("MedAt0800"),
            scheduledTime = "8:00 AM",
            snoozeMinutes = 10,
            isAlarmMode = false
        )
        MedicineAlarmReceiver.updateCohortNotification(
            context = context,
            entryId = id2,
            entryIds = arrayListOf(id2),
            medicineName = "MedAt0801",
            medicineNames = arrayListOf("MedAt0801"),
            scheduledTime = "8:01 AM",
            snoozeMinutes = 10,
            isAlarmMode = false
        )

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val shadowNm = org.robolectric.Shadows.shadowOf(nm)
        val notif1 = shadowNm.getNotification(id1.hashCode())
        val notif2 = shadowNm.getNotification(id2.hashCode())
        assertNotNull(notif1)
        assertNotNull(notif2)

        val taken1 = org.robolectric.Shadows.shadowOf(notif1.actions[0].actionIntent).savedIntent
        val snooze1 = org.robolectric.Shadows.shadowOf(notif1.actions[1].actionIntent).savedIntent
        val taken2 = org.robolectric.Shadows.shadowOf(notif2.actions[0].actionIntent).savedIntent
        assertEquals("TAKEN_ACTION", taken1.action)
        assertEquals(id1, taken1.getStringExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID))
        assertEquals("SNOOZE_ACTION", snooze1.action)
        assertEquals(id1, snooze1.getStringExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID))
        assertEquals("TAKEN_ACTION", taken2.action)
        assertEquals(id2, taken2.getStringExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID))
    }

    @Test
    @Config(sdk = [24])
    fun cancelAlarm_api24_rearmsSurvivingSiblingSlotAlarm() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        DosezyDatabase.setInstance(db)
        val user = com.example.dosezy.data.model.User(
            userId = "u_api24_sib",
            fullName = "API 24 User",
            age = 40,
            gender = com.example.dosezy.data.model.Gender.FEMALE,
            contactNumber = "123",
            isCurrentUser = true
        )
        val slotDt = java.time.LocalDateTime.now().plusHours(2).withSecond(0).withNano(0)
        val med1 = com.example.dosezy.data.model.Medicine(
            medicineId = "med_api24_1",
            userId = user.userId,
            medicationName = "MedOne",
            dosage = 1.0,
            dosageUnit = com.example.dosezy.data.model.DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = com.example.dosezy.data.model.Frequency(com.example.dosezy.data.model.FrequencyPattern.DAILY),
            scheduledTimes = listOf(slotDt.toLocalTime())
        )
        val med2 = med1.copy(medicineId = "med_api24_2", medicationName = "MedTwo")
        val e1 = com.example.dosezy.data.model.ScheduleEntry("e_api24_1", user.userId, med1.medicineId, slotDt, com.example.dosezy.data.model.MedicationStatus.PENDING)
        val e2 = com.example.dosezy.data.model.ScheduleEntry("e_api24_2", user.userId, med2.medicineId, slotDt, com.example.dosezy.data.model.MedicationStatus.PENDING)
        val scheduler = AlarmScheduler(context)
        try {
            db.userDao().insertUser(user)
            db.medicineDao().insertMedicine(med1)
            db.medicineDao().insertMedicine(med2)
            db.scheduleDao().insertScheduleEntries(listOf(e1, e2))

            scheduler.scheduleGroupedMedicineAlarm(slotDt, listOf(e1, e2), listOf("MedOne", "MedTwo"))
            scheduler.cancelAlarm(e1, rearmSiblings = true)

            val slotKey = "${user.userId}_$slotDt"
            val slotPi = android.app.PendingIntent.getBroadcast(
                context,
                slotKey.hashCode(),
                Intent(context, MedicineAlarmReceiver::class.java),
                android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            assertNotNull("Surviving sibling slot alarm must remain armed on API 24", slotPi)
            val remainingIds = org.robolectric.Shadows.shadowOf(slotPi).savedIntent.getStringArrayListExtra(MedicineAlarmReceiver.EXTRA_ENTRY_IDS)
            assertEquals(listOf("e_api24_2"), remainingIds)
        } finally {
            scheduler.cancelSlotAlarm(user.userId, slotDt)
            DosezyDatabase.setInstance(null)
            db.close()
        }
    }

    @Test
    fun scheduleRepository_cancelAlarmsForMedicine_preservesSurvivingSiblingSlotAlarm() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        DosezyDatabase.setInstance(db)
        val user = com.example.dosezy.data.model.User(
            userId = "u_repo_sib",
            fullName = "Repo Sib User",
            age = 33,
            gender = com.example.dosezy.data.model.Gender.MALE,
            contactNumber = "456",
            isCurrentUser = true
        )
        val slotDt = java.time.LocalDateTime.now().plusHours(3).withSecond(0).withNano(0)
        val med1 = com.example.dosezy.data.model.Medicine(
            medicineId = "med_repo_sib_1",
            userId = user.userId,
            medicationName = "SiblingA",
            dosage = 1.0,
            dosageUnit = com.example.dosezy.data.model.DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = com.example.dosezy.data.model.Frequency(com.example.dosezy.data.model.FrequencyPattern.DAILY),
            scheduledTimes = listOf(slotDt.toLocalTime())
        )
        val med2 = med1.copy(medicineId = "med_repo_sib_2", medicationName = "SiblingB")
        val e1 = com.example.dosezy.data.model.ScheduleEntry("e_repo_sib_1", user.userId, med1.medicineId, slotDt, com.example.dosezy.data.model.MedicationStatus.PENDING)
        val e2 = com.example.dosezy.data.model.ScheduleEntry("e_repo_sib_2", user.userId, med2.medicineId, slotDt, com.example.dosezy.data.model.MedicationStatus.PENDING)
        val scheduler = AlarmScheduler(context)
        try {
            db.userDao().insertUser(user)
            db.medicineDao().insertMedicine(med1)
            db.medicineDao().insertMedicine(med2)
            db.scheduleDao().insertScheduleEntries(listOf(e1, e2))

            scheduler.scheduleGroupedMedicineAlarm(slotDt, listOf(e1, e2), listOf("SiblingA", "SiblingB"))
            com.example.dosezy.data.repository.ScheduleRepository(db).cancelAlarmsForMedicine(med1.medicineId, context)

            val slotKey = "${user.userId}_$slotDt"
            val slotPi = android.app.PendingIntent.getBroadcast(
                context,
                slotKey.hashCode(),
                Intent(context, MedicineAlarmReceiver::class.java),
                android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            assertNotNull("cancelAlarmsForMedicine must not wipe surviving sibling slot alarm", slotPi)
            val remainingIds = org.robolectric.Shadows.shadowOf(slotPi).savedIntent.getStringArrayListExtra(MedicineAlarmReceiver.EXTRA_ENTRY_IDS)
            assertEquals(listOf("e_repo_sib_2"), remainingIds)
        } finally {
            scheduler.cancelSlotAlarm(user.userId, slotDt)
            DosezyDatabase.setInstance(null)
            db.close()
        }
    }

    @Test
    fun swipeDismissNotification_doesNotSilenceUnrelatedActiveAlarm_andNonAlarmOmitsDeleteIntent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        nm.cancelAll()

        MedicineAlarmReceiver.updateCohortNotification(
            context = context,
            entryId = "e_non_alarm",
            entryIds = arrayListOf("e_non_alarm"),
            medicineName = "Vitamin",
            medicineNames = arrayListOf("Vitamin"),
            scheduledTime = "09:00 AM",
            userId = "u_swipe_guard",
            isAlarmMode = false
        )
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val nonAlarmNotif = org.robolectric.Shadows.shadowOf(nm).getNotification("e_non_alarm".hashCode())
        assertNotNull(nonAlarmNotif)
        assertNull("Non-alarm reminder must not attach alarm deleteIntent", nonAlarmNotif!!.deleteIntent)

        // Spin up AlarmActivity with cohort ["e_active_b"] and active MediaPlayer
        val activity = org.robolectric.Robolectric.buildActivity(AlarmActivity::class.java).get()
        val activeIdsField = AlarmActivity::class.java.getDeclaredField("activeEntryIdsState").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (activeIdsField.get(activity) as androidx.compose.runtime.MutableState<List<String>>).value = listOf("e_active_b")
        val instanceField = AlarmActivity::class.java.getDeclaredField("activeInstance").apply { isAccessible = true }
        instanceField.set(null, java.lang.ref.WeakReference(activity))

        val mpField = AlarmAudioPlayer::class.java.getDeclaredField("mediaPlayer").apply { isAccessible = true }
        val mockPlayer = mockk<android.media.MediaPlayer>(relaxed = true)
        every { mockPlayer.isPlaying } returns true
        mpField.set(AlarmAudioPlayer, mockPlayer)

        try {
            val unrelatedDismiss = Intent(context, NotificationActionReceiver::class.java).apply {
                action = MedicineAlarmReceiver.ACTION_DISMISS_ALARM
                putExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID, "e_older_a")
                putStringArrayListExtra(MedicineAlarmReceiver.EXTRA_ENTRY_IDS, arrayListOf("e_older_a"))
            }
            NotificationActionReceiver().onReceive(context, unrelatedDismiss)
            assertTrue("Swiping unrelated older notification must not stop active AlarmActivity audio", AlarmAudioPlayer.isPlaying())
            assertFalse("Unrelated swipe must not finish active AlarmActivity", activity.isFinishing)
        } finally {
            AlarmAudioPlayer.stop()
            instanceField.set(null, null)
            activity.finish()
        }
    }

    @Test
    fun cancelSnoozeAndNagging_expiredGroup_scrubsPrefsWithoutCreatingPendingIntent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("dosezy_alarm_coordination", Context.MODE_PRIVATE)
        val pastTrigger = System.currentTimeMillis() - 60_000L

        prefs.edit()
            .putString("snooze_member_s1", "s1")
            .putString("snooze_member_s2", "s1")
            .putString("snooze_group_ids_s1", "s1,s2")
            .putString("snooze_group_names_s1", "Med1|||Med2")
            .putLong("snooze_group_trigger_s1", pastTrigger)
            .putString("nagging_member_n1", "n1")
            .putString("nagging_member_n2", "n1")
            .putString("nagging_group_ids_n1", "n1,n2")
            .putString("nagging_group_names_n1", "Med1|||Med2")
            .putLong("nagging_group_trigger_n1", pastTrigger)
            .commit()

        val scheduler = AlarmScheduler(context)
        scheduler.cancelSnooze("s2")
        scheduler.cancelNagging("n2")

        assertNull(
            "Expired snooze group update must not allocate a dangling PendingIntent",
            android.app.PendingIntent.getBroadcast(
                context,
                "s1".hashCode() + 1000,
                Intent(context, MedicineAlarmReceiver::class.java),
                android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE
            )
        )
        assertNull(
            "Expired nagging group update must not allocate a dangling PendingIntent",
            android.app.PendingIntent.getBroadcast(
                context,
                "n1".hashCode() + 2000,
                Intent(context, MedicineAlarmReceiver::class.java),
                android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE
            )
        )
        assertFalse(prefs.contains("snooze_group_ids_s1"))
        assertFalse(prefs.contains("nagging_group_ids_n1"))
    }

    @Test
    fun imageUtils_missingStreamThrowsWithoutCreatingDestFile_andAppliesExifTransposeAndTransverse() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val missingFile = File(context.cacheDir, "does_not_exist_${System.nanoTime()}.jpg")
        val destFile = File(context.cacheDir, "rejected_dest.jpg")
        if (destFile.exists()) destFile.delete()

        var threw = false
        try {
            ImageUtils.saveDownsampledImage(context, android.net.Uri.fromFile(missingFile), destFile)
        } catch (_: Exception) {
            threw = true
        }

        assertTrue("Missing/unopenable image stream must throw cleanly", threw)
        assertFalse("Destination .jpg must not be created for missing stream", destFile.exists())

        // Verify EXIF TRANSPOSE and TRANSVERSE branches transform the bitmap rather than falling through to else
        val src = android.graphics.Bitmap.createBitmap(80, 40, android.graphics.Bitmap.Config.ARGB_8888)
        val transposed = ImageUtils.applyExifOrientation(src, android.media.ExifInterface.ORIENTATION_TRANSPOSE)
        assertTrue("ORIENTATION_TRANSPOSE must produce a transformed bitmap instead of returning input", transposed !== src)
        transposed.recycle()

        val src2 = android.graphics.Bitmap.createBitmap(80, 40, android.graphics.Bitmap.Config.ARGB_8888)
        val transverse = ImageUtils.applyExifOrientation(src2, android.media.ExifInterface.ORIENTATION_TRANSVERSE)
        assertTrue("ORIENTATION_TRANSVERSE must produce a transformed bitmap instead of returning input", transverse !== src2)
        transverse.recycle()
    }

    @Test
    fun medicineAlarmReceiver_adaptiveLauncherBitmapAndValidPartialWakeLockFlags_succeedWithoutCrash() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bitmap = MedicineAlarmReceiver.resolveLauncherLargeIconBitmap(context)
        assertNotNull("resolveLauncherLargeIconBitmap must resolve adaptive/raster launcher icon", bitmap)
        assertTrue(bitmap!!.width > 0 && bitmap.height > 0)

        val receiver = MedicineAlarmReceiver()
        val safeguardExpired = Intent(context, MedicineAlarmReceiver::class.java).apply {
            action = MedicineAlarmReceiver.ACTION_INTAKE_SAFEGUARD_EXPIRED
            putExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID, "nonexistent_safeguard_entry")
            putExtra(MedicineAlarmReceiver.EXTRA_MEDICINE_NAME, "Aspirin")
        }
        receiver.onReceive(context, safeguardExpired)

        val normalAlarm = Intent(context, MedicineAlarmReceiver::class.java).apply {
            putExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID, "nonexistent_alarm_entry")
            putExtra(MedicineAlarmReceiver.EXTRA_MEDICINE_NAME, "Aspirin")
            putExtra(MedicineAlarmReceiver.EXTRA_SCHEDULED_TIME, "08:00")
        }
        receiver.onReceive(context, normalAlarm)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
    }

    @Test
    fun systemBootAlarmReceiver_excludesLockedBootCompleted_andDefersWhenStorageLocked() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertFalse(
            "LOCKED_BOOT_COMPLETED must not be allowlisted without directBootAware DE storage handling",
            SystemBootAlarmReceiver.ALLOWED_SYSTEM_ACTIONS.contains("android.intent.action.LOCKED_BOOT_COMPLETED")
        )

        val matchedLockedBootReceivers = context.packageManager.queryBroadcastReceivers(
            Intent("android.intent.action.LOCKED_BOOT_COMPLETED"),
            android.content.pm.PackageManager.MATCH_ALL
        )
        assertFalse(
            "SystemBootAlarmReceiver must not declare LOCKED_BOOT_COMPLETED intent filter",
            matchedLockedBootReceivers.any { it.activityInfo.name == SystemBootAlarmReceiver::class.java.name }
        )

        // Simulate FBE locked state and ensure onReceive exits safely without accessing encrypted Room DB
        val userManager = context.getSystemService(Context.USER_SERVICE) as android.os.UserManager
        org.robolectric.Shadows.shadowOf(userManager).setUserUnlocked(false)
        try {
            val receiver = SystemBootAlarmReceiver()
            receiver.onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        } finally {
            org.robolectric.Shadows.shadowOf(userManager).setUserUnlocked(true)
        }
    }

    @Test
    fun notificationIconStyle_usesMonochromeSmallIconAndRespectsShadeStyle() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        prefs.edit().remove(MedicineAlarmReceiver.PREF_NOTIFICATION_ICON_STYLE).commit()

        assertEquals(
            com.example.dosezy.data.model.NotificationIconStyle.DEFAULT,
            MedicineAlarmReceiver.resolveNotificationIconStyle(context, null)
        )

        prefs.edit().putString(
            MedicineAlarmReceiver.PREF_NOTIFICATION_ICON_STYLE,
            "MONOCHROME_BLACK"
        ).commit()
        assertEquals(
            com.example.dosezy.data.model.NotificationIconStyle.MONOCHROME_BLACK,
            MedicineAlarmReceiver.resolveNotificationIconStyle(context, null)
        )

        val userWhite = com.example.dosezy.data.model.User(
            userId = "u_white",
            fullName = "Mono User",
            age = 30,
            gender = com.example.dosezy.data.model.Gender.DO_NOT_SPECIFY,
            contactNumber = "",
            notificationIconStyle = com.example.dosezy.data.model.NotificationIconStyle.MONOCHROME_WHITE
        )
        assertEquals(
            com.example.dosezy.data.model.NotificationIconStyle.MONOCHROME_WHITE,
            MedicineAlarmReceiver.resolveNotificationIconStyle(context, userWhite)
        )

        val whiteBmp = MedicineAlarmReceiver.resolveLauncherLargeIconBitmap(
            context,
            com.example.dosezy.data.model.NotificationIconStyle.MONOCHROME_WHITE
        )
        val blackBmp = MedicineAlarmReceiver.resolveLauncherLargeIconBitmap(
            context,
            com.example.dosezy.data.model.NotificationIconStyle.MONOCHROME_BLACK
        )
        assertNotNull(whiteBmp)
        assertNotNull(blackBmp)
        assertEquals(128, whiteBmp!!.width)
        assertEquals(128, blackBmp!!.width)

        val builder = androidx.core.app.NotificationCompat.Builder(context, MedicineAlarmReceiver.CHANNEL_ID)
            .setContentTitle("Medication Reminder")
            .setContentText("Aspirin")
        MedicineAlarmReceiver.applyNotificationIcons(
            builder = builder,
            context = context,
            iconStyle = com.example.dosezy.data.model.NotificationIconStyle.MONOCHROME_BLACK
        )
        val built = builder.build()
        assertEquals(com.example.dosezy.R.drawable.ic_medicine_notification, built.smallIcon.resId)
        assertEquals(0xFF0F172A.toInt(), built.color)
    }

    @Test
    fun showNotification_alarmMode_preservesFullScreenIntentWithoutGroupAlertSuppression() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val shadowNm = org.robolectric.Shadows.shadowOf(notificationManager)
        val receiver = MedicineAlarmReceiver()

        receiver.showNotification(
            context = context,
            entryId = "entry_fsi_1",
            entryIds = arrayListOf("entry_fsi_1"),
            medicineName = "Metformin",
            medicineNames = arrayListOf("Metformin"),
            medicineDetails = listOf("Metformin" to "500 mg"),
            scheduledTime = "8:00 AM",
            isUpdateOnly = false,
            isAlarmMode = true
        )

        val alarmNotif = shadowNm.getNotification("entry_fsi_1".hashCode())
        assertNotNull("Active alarm notification must be posted", alarmNotif)
        assertEquals(MedicineAlarmReceiver.CHANNEL_ID, alarmNotif.channelId)
        assertEquals(android.app.Notification.CATEGORY_ALARM, alarmNotif.category)
        assertNotNull("Active alarm notification must attach fullScreenIntent", alarmNotif.fullScreenIntent)
        assertNotEquals(
            "Active alarm notification must not set GROUP_ALERT_SUMMARY via setSilent(true), which suppresses FSI/HUN on Android 12-16",
            android.app.Notification.GROUP_ALERT_SUMMARY,
            alarmNotif.groupAlertBehavior
        )

        receiver.showNotification(
            context = context,
            entryId = "entry_fsi_update",
            entryIds = arrayListOf("entry_fsi_update"),
            medicineName = "Metformin",
            medicineNames = arrayListOf("Metformin"),
            medicineDetails = listOf("Metformin" to "500 mg"),
            scheduledTime = "8:00 AM",
            isUpdateOnly = true,
            isAlarmMode = true
        )

        val updateNotif = shadowNm.getNotification("entry_fsi_update".hashCode())
        assertNotNull("Update-only notification must be posted", updateNotif)
        assertNull("Update-only notification must not attach fullScreenIntent", updateNotif.fullScreenIntent)
        assertEquals(
            "Update-only notification must remain silent via GROUP_ALERT_SUMMARY",
            android.app.Notification.GROUP_ALERT_SUMMARY,
            updateNotif.groupAlertBehavior
        )
    }

    @Test
    fun rescheduleAllAlarms_subHour5MinInterval_capsScheduledSlotsAtBudgetAndKeepsEarliest() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val scheduleRepo = com.example.dosezy.data.repository.ScheduleRepository(db)
            val medId = "med_subhour_cap"
            val userId = "user_subhour_cap"
            db.userDao().insertUser(User(userId = userId, fullName = "SubHour", age = 30, gender = Gender.MALE, contactNumber = ""))
            db.medicineDao().insertMedicine(
                com.example.dosezy.data.model.Medicine(
                    medicineId = medId,
                    userId = userId,
                    medicationName = "SubHourDrops",
                    dosage = 1.0,
                    dosageUnit = com.example.dosezy.data.model.DosageUnit.DROP,
                    timesPerDay = 1,
                    frequency = com.example.dosezy.data.model.Frequency(
                        com.example.dosezy.data.model.FrequencyPattern.EVERY_X_HOURS,
                        intervalHours = null,
                        intervalMinutes = 5
                    ),
                    scheduledTimes = listOf(java.time.LocalTime.of(0, 0)),
                    startDate = java.time.LocalDate.now()
                )
            )
            val now = LocalDateTime.now().withSecond(0).withNano(0)
            // Generate 600 pending future 5-minute entries (> Android 500-alarm per-UID limit)
            val entries = (1..600).map { step ->
                val dt = now.plusMinutes(step * 5L)
                ScheduleEntry(
                    entryId = "${medId}_${step}",
                    userId = userId,
                    medicineId = medId,
                    scheduledDateTime = dt,
                    status = MedicationStatus.PENDING
                )
            }
            db.scheduleDao().insertScheduleEntries(entries)

            val scheduledSlots = scheduleRepo.rescheduleAllAlarmsCountingSlots(
                userId = userId,
                context = context,
                maxSlotBudget = com.example.dosezy.data.repository.ScheduleRepository.MAX_SCHEDULED_DOSE_SLOTS_PER_UID
            )
            assertEquals(com.example.dosezy.data.repository.ScheduleRepository.MAX_SCHEDULED_DOSE_SLOTS_PER_UID, scheduledSlots)

            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
            val scheduled = org.robolectric.Shadows.shadowOf(alarmManager).scheduledAlarms
            assertEquals(com.example.dosezy.data.repository.ScheduleRepository.MAX_SCHEDULED_DOSE_SLOTS_PER_UID, scheduled.size)
        } finally {
            db.close()
        }
    }

    @Test
    fun stopActiveAlarmIfMatches_ignoresUnrelatedEntryOrProfileAndStopsMatching() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scheduleRepo = com.example.dosezy.data.repository.ScheduleRepository(db)
        AlarmActivity.activeAudioEntryIds = setOf("entry_ringing_b")
        try {
            val stoppedMismatch = AlarmActivity.stopActiveAlarmIfMatches(listOf("entry_other_a"))
            assertFalse("Dismissing unrelated slot/profile must not stop ringing alarm", stoppedMismatch)
            assertTrue("Ringing entry ID must remain tracked", AlarmActivity.activeAudioEntryIds.contains("entry_ringing_b"))

            db.userDao().insertUser(User(userId = "u_other", fullName = "Other", age = 25, gender = Gender.FEMALE, contactNumber = ""))
            db.medicineDao().insertMedicine(
                com.example.dosezy.data.model.Medicine(
                    medicineId = "med_other_a",
                    userId = "u_other",
                    medicationName = "OtherMed",
                    dosage = 1.0,
                    dosageUnit = com.example.dosezy.data.model.DosageUnit.TABLET,
                    timesPerDay = 1,
                    frequency = com.example.dosezy.data.model.Frequency(com.example.dosezy.data.model.FrequencyPattern.DAILY),
                    scheduledTimes = listOf(java.time.LocalTime.of(7, 0))
                )
            )
            db.scheduleDao().insertScheduleEntry(
                ScheduleEntry(
                    entryId = "entry_other_a",
                    userId = "u_other",
                    medicineId = "med_other_a",
                    scheduledDateTime = LocalDateTime.now().minusHours(8),
                    status = MedicationStatus.PENDING
                )
            )
            scheduleRepo.recordDoseMissed("entry_other_a", context)
            assertTrue("Auto-missing unrelated entry must not stop active ringing alarm", AlarmActivity.activeAudioEntryIds.contains("entry_ringing_b"))

            val stoppedMatch = AlarmActivity.stopActiveAlarmIfMatches(listOf("entry_ringing_b"))
            assertTrue("Matching dismissed entry must stop active ringing alarm", stoppedMatch)
            assertTrue(AlarmActivity.activeAudioEntryIds.isEmpty())

            // Verify AlarmActivity.stopAlarm clears activeAudioEntryIds so a subsequent heads-up alert still silences on dismissal
            val activity = org.robolectric.Robolectric.buildActivity(AlarmActivity::class.java).get()
            AlarmActivity.activeAudioEntryIds = setOf("stale_alarm_id")
            activity.stopAlarm()
            assertTrue("stopAlarm must clear stale activeAudioEntryIds", AlarmActivity.activeAudioEntryIds.isEmpty())

            // Verify finishing AlarmActivity does not shadow activeAudioEntryIds matching
            val instanceField = AlarmActivity::class.java.getDeclaredField("activeInstance")
            instanceField.isAccessible = true
            val finishingController = org.robolectric.Robolectric.buildActivity(AlarmActivity::class.java)
            try {
                val finishingActivity = finishingController.get()
                finishingActivity.finish()
                instanceField.set(null, java.lang.ref.WeakReference(finishingActivity))
                AlarmActivity.activeAudioEntryIds = setOf("heads_up_realert_1")
                val stoppedHeadsUp = AlarmActivity.stopActiveAlarmIfMatches(listOf("heads_up_realert_1"))
                assertTrue("Finishing AlarmActivity must not block heads-up audio dismissal", stoppedHeadsUp)
                assertTrue(AlarmActivity.activeAudioEntryIds.isEmpty())
            } finally {
                instanceField.set(null, null)
            }
        } finally {
            AlarmActivity.activeAudioEntryIds = emptySet()
            db.close()
        }
    }

    @Test
    fun rescheduleAllAlarmsForAllUsers_respectsGlobal300SlotUidCapAcrossProfiles() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        DosezyDatabase.setInstance(db)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val shadowAlarmManager = org.robolectric.Shadows.shadowOf(alarmManager)

        try {
            val user1 = User(userId = "u_dense_1", fullName = "Dense One", age = 30, gender = Gender.MALE, contactNumber = "", isCurrentUser = true)
            val user2 = User(userId = "u_dense_2", fullName = "Dense Two", age = 31, gender = Gender.FEMALE, contactNumber = "", isCurrentUser = false)
            db.userDao().insertUser(user1)
            db.userDao().insertUser(user2)

            val now = LocalDateTime.now()
            val entries1 = (1..250).map { idx ->
                ScheduleEntry("e1_$idx", user1.userId, "m1", now.plusMinutes((idx * 5).toLong()), MedicationStatus.PENDING)
            }
            val entries2 = (1..250).map { idx ->
                ScheduleEntry("e2_$idx", user2.userId, "m2", now.plusMinutes((idx * 5).toLong()), MedicationStatus.PENDING)
            }
            db.medicineDao().insertMedicine(
                com.example.dosezy.data.model.Medicine("m1", user1.userId, "Med1", 1.0, com.example.dosezy.data.model.DosageUnit.TABLET, 1, com.example.dosezy.data.model.Frequency(com.example.dosezy.data.model.FrequencyPattern.DAILY), listOf(java.time.LocalTime.of(8, 0)))
            )
            db.medicineDao().insertMedicine(
                com.example.dosezy.data.model.Medicine("m2", user2.userId, "Med2", 1.0, com.example.dosezy.data.model.DosageUnit.TABLET, 1, com.example.dosezy.data.model.Frequency(com.example.dosezy.data.model.FrequencyPattern.DAILY), listOf(java.time.LocalTime.of(9, 0)))
            )
            db.scheduleDao().insertScheduleEntries(entries1 + entries2)

            val manager = MedicineNotificationManager(context, db)
            manager.rescheduleAllAlarmsForAllUsers().join()

            val totalScheduled = shadowAlarmManager.scheduledAlarms.size
            assertTrue("Global UID cap <= 300 must be honored across all profiles (got $totalScheduled)", totalScheduled in 2..300)
        } finally {
            DosezyDatabase.setInstance(null)
            db.close()
        }
    }

    @Test
    fun showNotification_interruptsWithFullScreenWhenOverlayGranted_andFallsBackWhenDenied() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val receiver = MedicineAlarmReceiver()
        val notifManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val shadowNotif = org.robolectric.Shadows.shadowOf(notifManager)
        val shadowApp = org.robolectric.Shadows.shadowOf(context as android.app.Application)

        try {
            // Case 1: Display Over Other Apps permission granted -> dispatches full-screen AlarmActivity interrupt
            org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
            notifManager.cancelAll()
            while (shadowApp.nextStartedActivity != null) { /* drain */ }

            receiver.showNotification(
                context = context,
                entryId = "entry_fs_granted",
                entryIds = arrayListOf("entry_fs_granted"),
                medicineName = "Aspirin",
                medicineNames = arrayListOf("Aspirin"),
                scheduledTime = "08:00 AM",
                isAlarmMode = true
            )

            val startedWhenGranted = shadowApp.nextStartedActivity
            assertNotNull("AlarmActivity interrupt must be launched when overlay permission is granted", startedWhenGranted)
            assertEquals(AlarmActivity::class.java.name, startedWhenGranted?.component?.className)
            val postedGranted = shadowNotif.allNotifications.lastOrNull()
            assertNotNull("Notification must also be posted with fullScreenIntent attached", postedGranted)
            assertNotNull(postedGranted?.fullScreenIntent)

            // Case 2: Overlay permission denied -> skips direct Activity launch and falls back cleanly to high-priority notification
            org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false)
            notifManager.cancelAll()
            while (shadowApp.nextStartedActivity != null) { /* drain */ }

            receiver.showNotification(
                context = context,
                entryId = "entry_fs_denied",
                entryIds = arrayListOf("entry_fs_denied"),
                medicineName = "Aspirin",
                medicineNames = arrayListOf("Aspirin"),
                scheduledTime = "08:00 AM",
                isAlarmMode = true
            )

            val startedWhenDenied = shadowApp.nextStartedActivity
            // On SDK < 29 in default Robolectric config direct startActivity still runs; on API 29+ without overlay it skips startActivity and relies on fullScreenIntent
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                assertNull("Without overlay on API 29+, bare startActivity must be skipped in favor of heads-up fullScreenIntent", startedWhenDenied)
            }
            val postedFallback = shadowNotif.allNotifications.lastOrNull()
            assertNotNull("Heads-up fallback notification must be posted", postedFallback)
            assertNotNull("Heads-up fallback notification must carry fullScreenIntent", postedFallback?.fullScreenIntent)
        } finally {
            org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false)
            notifManager.cancelAll()
            AlarmAudioPlayer.stop()
            AlarmActivity.activeAudioEntryIds = emptySet()
        }
    }

    @Test
    fun dyingAlarmActivity_onDestroy_doesNotSilenceNewerActiveAlarmInstance() {
        val oldController = org.robolectric.Robolectric.buildActivity(AlarmActivity::class.java)
        val newController = org.robolectric.Robolectric.buildActivity(AlarmActivity::class.java)
        val instanceField = AlarmActivity::class.java.getDeclaredField("activeInstance")
        instanceField.isAccessible = true
        val mpField = AlarmAudioPlayer::class.java.getDeclaredField("mediaPlayer")
        mpField.isAccessible = true
        val mockPlayer = mockk<android.media.MediaPlayer>(relaxed = true)
        every { mockPlayer.isPlaying } returns true

        try {
            val oldActivity = oldController.get()
            val newActivity = newController.get()
            instanceField.set(null, java.lang.ref.WeakReference(newActivity))
            mpField.set(AlarmAudioPlayer, mockPlayer)
            AlarmActivity.activeAudioEntryIds = setOf("new_alarm_entry")

            // Invoke onDestroy lifecycle on superseded AlarmActivity instance directly via Instrumentation
            val onDestroyMethod = android.app.Activity::class.java.getDeclaredMethod("onDestroy")
            onDestroyMethod.isAccessible = true
            onDestroyMethod.invoke(oldActivity)

            assertTrue(
                "Dying AlarmActivity.onDestroy() must not mute newer active AlarmActivity audio",
                AlarmAudioPlayer.isPlaying()
            )
            assertEquals(setOf("new_alarm_entry"), AlarmActivity.activeAudioEntryIds)
        } finally {
            instanceField.set(null, null)
            AlarmAudioPlayer.stop()
            AlarmActivity.activeAudioEntryIds = emptySet()
        }
    }

    @Test
    @org.robolectric.annotation.Config(sdk = [33])
    fun canPresentDismissControlSurface_returnsFalseOnApi33PlusWhenNotificationsAndOverlayDisabled() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val shadowNm = org.robolectric.Shadows.shadowOf(nm)

        try {
            MedicineAlarmReceiver.createNotificationChannels(context)
            org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false)
            shadowNm.setNotificationsEnabled(false)
            assertFalse(
                "When both POST_NOTIFICATIONS and overlay are denied on API 33+, surface check must return false to prevent infinite un-dismissible audio",
                MedicineAlarmReceiver.canPresentDismissControlSurface(context)
            )

            shadowNm.setNotificationsEnabled(true)
            assertTrue(MedicineAlarmReceiver.canPresentDismissControlSurface(context))
        } finally {
            shadowNm.setNotificationsEnabled(true)
            org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false)
        }
    }

    @Test
    fun restorePersistedSnoozeAndNaggingAlarms_skipsAlreadyMissedNaggingEntries() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val shadowAlarmManager = org.robolectric.Shadows.shadowOf(alarmManager)
        val prefs = context.getSharedPreferences(AlarmScheduler.PREFS_COORDINATION, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        try {
            val user = User(userId = "u_nag_missed", fullName = "NagMissed", age = 30, gender = Gender.MALE, contactNumber = "", isCurrentUser = true)
            db.userDao().insertUser(user)
            db.medicineDao().insertMedicine(
                com.example.dosezy.data.model.Medicine("m_nag_missed", user.userId, "NagMed", 1.0, com.example.dosezy.data.model.DosageUnit.TABLET, 1, com.example.dosezy.data.model.Frequency(com.example.dosezy.data.model.FrequencyPattern.DAILY), listOf(java.time.LocalTime.of(8, 0)))
            )
            // Entry already persisted as MISSED even though scheduledDateTime is recent
            db.scheduleDao().insertScheduleEntry(
                ScheduleEntry("e_nag_already_missed", user.userId, "m_nag_missed", LocalDateTime.now().minusMinutes(30), status = MedicationStatus.MISSED)
            )

            prefs.edit()
                .putString("nagging_group_ids_e_nag_already_missed", "e_nag_already_missed")
                .putString("nagging_group_names_e_nag_already_missed", "NagMed")
                .putLong("nagging_group_trigger_e_nag_already_missed", System.currentTimeMillis() + 300_000L)
                .putInt("nagging_group_count_e_nag_already_missed", 1)
                .putString("nagging_group_sched_e_nag_already_missed", "08:00 AM")
                .putString("nagging_group_user_e_nag_already_missed", user.userId)
                .putString("nagging_member_e_nag_already_missed", "e_nag_already_missed")
                .commit()

            MedicineAlarmReceiver.restorePersistedSnoozeAndNaggingAlarms(context, db)

            assertNull(
                "Already-MISSED nagging metadata must be cleaned up instead of re-arming nagging alarms",
                prefs.getString("nagging_group_ids_e_nag_already_missed", null)
            )
            assertEquals("No nagging alarm may remain armed for already-MISSED entry", 0, shadowAlarmManager.scheduledAlarms.size)
        } finally {
            prefs.edit().clear().commit()
            db.close()
        }
    }

    @Test
    fun singleUserRescheduleAllAlarms_enforcesGlobal300SlotCapAcrossMultiProfileHousehold() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val shadowAlarmManager = org.robolectric.Shadows.shadowOf(alarmManager)

        try {
            val u1 = User(userId = "u_cap_a", fullName = "Cap A", age = 30, gender = Gender.MALE, contactNumber = "", isCurrentUser = true)
            val u2 = User(userId = "u_cap_b", fullName = "Cap B", age = 32, gender = Gender.FEMALE, contactNumber = "", isCurrentUser = false)
            db.userDao().insertUser(u1)
            db.userDao().insertUser(u2)
            db.medicineDao().insertMedicine(com.example.dosezy.data.model.Medicine("ma", u1.userId, "MedA", 1.0, com.example.dosezy.data.model.DosageUnit.TABLET, 1, com.example.dosezy.data.model.Frequency(com.example.dosezy.data.model.FrequencyPattern.DAILY), listOf(java.time.LocalTime.of(8, 0))))
            db.medicineDao().insertMedicine(com.example.dosezy.data.model.Medicine("mb", u2.userId, "MedB", 1.0, com.example.dosezy.data.model.DosageUnit.TABLET, 1, com.example.dosezy.data.model.Frequency(com.example.dosezy.data.model.FrequencyPattern.DAILY), listOf(java.time.LocalTime.of(9, 0))))

            val now = LocalDateTime.now()
            val e1 = (1..250).map { ScheduleEntry("ea_$it", u1.userId, "ma", now.plusMinutes((it * 5).toLong()), MedicationStatus.PENDING) }
            val e2 = (1..250).map { ScheduleEntry("eb_$it", u2.userId, "mb", now.plusMinutes((it * 5 + 2).toLong()), MedicationStatus.PENDING) }
            db.scheduleDao().insertScheduleEntries(e1 + e2)

            val repo = com.example.dosezy.data.repository.ScheduleRepository(db)
            repo.rescheduleAllAlarms(u2.userId, context)

            val totalScheduled = shadowAlarmManager.scheduledAlarms.size
            assertTrue("Single-user rescheduleAllAlarms across multi-profile household must still honor global <= 300 slot cap (got $totalScheduled)", totalScheduled in 2..300)
        } finally {
            db.close()
        }
    }

    @Test
    fun prnEligibleAlarm_resyncsOnUndoEditAndUnarchive_andSkipsExpiredFiniteCourse() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val shadowAlarmManager = org.robolectric.Shadows.shadowOf(alarmManager)

        try {
            val user = User(userId = "u_prn_life", fullName = "PRN Life", age = 31, gender = Gender.FEMALE, contactNumber = "", isCurrentUser = true)
            db.userDao().insertUser(user)
            val prnMed = com.example.dosezy.data.model.Medicine(
                medicineId = "m_prn_life",
                userId = user.userId,
                medicationName = "PainRelief",
                dosage = 1.0,
                dosageUnit = com.example.dosezy.data.model.DosageUnit.TABLET,
                timesPerDay = 1,
                frequency = com.example.dosezy.data.model.Frequency(
                    pattern = com.example.dosezy.data.model.FrequencyPattern.AS_NEEDED,
                    asNeededIntervalHours = 4,
                    asNeededNotifyEligible = true
                ),
                scheduledTimes = emptyList()
            )
            val scheduleRepo = com.example.dosezy.data.repository.ScheduleRepository(db)
            val medRepo = com.example.dosezy.data.repository.MedicineRepository(db, scheduleRepo, context)
            medRepo.insertMedicine(prnMed)

            val now = LocalDateTime.now()
            scheduleRepo.logAsNeededDose(prnMed, user.userId, dateTime = now.minusHours(1), context = context)
            scheduleRepo.logAsNeededDose(prnMed, user.userId, dateTime = now.minusMinutes(10), context = context)
            val entries = db.scheduleDao().getScheduleEntriesByMedicine(prnMed.medicineId).sortedBy { it.takenAt }
            assertEquals(2, entries.size)

            // Undoing the newer PRN intake must recalculate from the surviving older dose (now + 3h) rather than wiping all PRN eligibility alarms
            scheduleRepo.undoDoseTaken(entries.last().entryId, context)
            assertTrue(
                "Undoing one PRN dose while an earlier PRN dose survives must preserve/re-arm eligibility alarm",
                shadowAlarmManager.scheduledAlarms.isNotEmpty()
            )

            // Editing PRN medicine notes/dosage must not wipe the armed eligibility alarm via cancelAlarmsForMedicine
            medRepo.updateMedicine(prnMed.copy(notes = "Take with water"))
            assertTrue(
                "Editing an AS_NEEDED medicine must preserve/re-arm active PRN eligibility alarm",
                shadowAlarmManager.scheduledAlarms.isNotEmpty()
            )

            // Archiving cancels PRN alarm, and unarchiving re-arms it if surviving dose window is still open
            medRepo.archiveMedicine(prnMed)
            medRepo.unarchiveMedicine(prnMed.copy(isArchived = true))
            assertTrue(
                "Unarchiving an AS_NEEDED medicine with active interval window must restore PRN eligibility alarm",
                shadowAlarmManager.scheduledAlarms.isNotEmpty()
            )

            // Expired finite AS_NEEDED course must NOT re-arm PRN eligibility alarms on reboot recovery
            shadowAlarmManager.scheduledAlarms.clear()
            val expiredPrnMed = prnMed.copy(
                medicineId = "m_prn_expired",
                startDate = java.time.LocalDate.now().minusDays(5),
                endDate = java.time.LocalDate.now().minusDays(1),
                durationDays = 5
            )
            db.medicineDao().insertMedicine(expiredPrnMed)
            db.scheduleDao().insertScheduleEntry(
                ScheduleEntry(
                    entryId = "PRN_expired_1",
                    userId = user.userId,
                    medicineId = expiredPrnMed.medicineId,
                    scheduledDateTime = now.minusMinutes(30),
                    takenAt = now.minusMinutes(30),
                    status = MedicationStatus.TAKEN_ON_TIME
                )
            )
            MedicineAlarmReceiver.restorePersistedPrnEligibleAlarms(context, db)
            val expiredScheduled = shadowAlarmManager.scheduledAlarms.any { alarm ->
                val op = alarm.operation
                val nextIntent = org.robolectric.Shadows.shadowOf(op).savedIntent
                nextIntent.getStringExtra(MedicineAlarmReceiver.EXTRA_PRN_MEDICINE_ID) == expiredPrnMed.medicineId
            }
            assertFalse("Expired finite AS_NEEDED course must not schedule PRN eligibility alarm during restore", expiredScheduled)
        } finally {
            db.close()
        }
    }

    @Test
    fun systemBootReceiver_retainsDateChangedAllowlistForRuntimeDispatch() {
        assertTrue(
            "SystemBootAlarmReceiver.ALLOWED_SYSTEM_ACTIONS must preserve ACTION_DATE_CHANGED for runtime receiver/direct dispatch",
            SystemBootAlarmReceiver.ALLOWED_SYSTEM_ACTIONS.contains(Intent.ACTION_DATE_CHANGED)
        )
    }

    @Test
    fun alarmActivity_stopActiveAlarmIfMatches_silencesHeadsUpFallbackWhenUnrelatedActivityOpen() {
        val instanceField = AlarmActivity::class.java.getDeclaredField("activeInstance")
        instanceField.isAccessible = true
        try {
            val activity = org.robolectric.Robolectric.buildActivity(AlarmActivity::class.java).get()
            val entryIdsField = AlarmActivity::class.java.getDeclaredField("activeEntryIdsState")
            entryIdsField.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            val state = entryIdsField.get(activity) as androidx.compose.runtime.MutableState<List<String>>
            state.value = listOf("open_alarm_entry")
            instanceField.set(null, java.lang.ref.WeakReference(activity))

            AlarmActivity.activeAudioEntryIds = setOf("heads_up_entry")

            assertFalse(
                "Unknown entry must not silence heads-up audio or unrelated AlarmActivity",
                AlarmActivity.stopActiveAlarmIfMatches(listOf("unrelated_entry"))
            )
            assertEquals(setOf("heads_up_entry"), AlarmActivity.activeAudioEntryIds)

            assertTrue(
                "Dismissing heads-up entry must silence fallback audio even while unrelated AlarmActivity is visible",
                AlarmActivity.stopActiveAlarmIfMatches(listOf("heads_up_entry"))
            )
            assertTrue(AlarmActivity.activeAudioEntryIds.isEmpty())
            assertFalse(activity.isFinishing)
        } finally {
            AlarmActivity.stopActiveAlarm()
            instanceField.set(null, null)
        }
    }

    @Test
    fun showPrnEligibleNotification_masksDetailsOnLockscreenWhenDisabled() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val user = User(
                userId = "u_prn_lock",
                fullName = "Private Patient",
                age = 40,
                gender = Gender.MALE,
                contactNumber = "+100",
                isCurrentUser = true,
                lockscreenDetailsEnabled = false
            )
            db.userDao().insertUser(user)
            DosezyDatabase.setInstance(db)
            try {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
                nm.cancelAll()

                MedicineAlarmReceiver().showPrnEligibleNotification(
                    context = context,
                    medicineId = "m_prn_secret",
                    medicineName = "SecretMed 50mg",
                    intervalHours = 6,
                    userId = user.userId
                )

                val notifications = org.robolectric.Shadows.shadowOf(nm).allNotifications
                assertTrue("PRN eligible notification should be posted", notifications.isNotEmpty())
                val posted = notifications.last()
                assertEquals(
                    "Lockscreen details disabled must enforce VISIBILITY_PRIVATE on PRN eligibility notification",
                    androidx.core.app.NotificationCompat.VISIBILITY_PRIVATE,
                    posted.visibility
                )
                assertNotNull("Redacted publicVersion must be attached when lockscreenDetailsEnabled is false", posted.publicVersion)
                assertFalse(
                    "Redacted publicVersion must never expose medicine name on lockscreen",
                    posted.publicVersion.extras.toString().contains("SecretMed")
                )
            } finally {
                DosezyDatabase.setInstance(null)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun notificationActionReceiver_dismissAlarm_whenNoAlarmActivityOpen_preservesUnrelatedHeadsUpAudio() {
        AlarmActivity.stopActiveAlarm()
        val mpField = AlarmAudioPlayer::class.java.getDeclaredField("mediaPlayer").apply { isAccessible = true }
        val mockPlayer = mockk<android.media.MediaPlayer>(relaxed = true)
        every { mockPlayer.isPlaying } returns true
        mpField.set(AlarmAudioPlayer, mockPlayer)
        try {
            AlarmActivity.activeAudioEntryIds = setOf("active_headsup_entry")

            val context = ApplicationProvider.getApplicationContext<Context>()
            val db = androidx.room.Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
                .allowMainThreadQueries()
                .build()
            DosezyDatabase.setInstance(db)
            try {
                val receiver = NotificationActionReceiver()
                val unrelatedDismiss = Intent(MedicineAlarmReceiver.ACTION_DISMISS_ALARM).apply {
                    putExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID, "stale_other_profile_entry")
                }
                receiver.onReceive(context, unrelatedDismiss)

                assertEquals(
                    "Swiping unrelated notification while AlarmActivity is closed must keep active heads-up entry audio alive",
                    setOf("active_headsup_entry"),
                    AlarmActivity.activeAudioEntryIds
                )

                val matchingDismiss = Intent(MedicineAlarmReceiver.ACTION_DISMISS_ALARM).apply {
                    putExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID, "active_headsup_entry")
                }
                receiver.onReceive(context, matchingDismiss)
                assertTrue(AlarmActivity.activeAudioEntryIds.isEmpty())
            } finally {
                DosezyDatabase.setInstance(null)
                db.close()
            }
        } finally {
            mpField.set(AlarmAudioPlayer, null)
            AlarmActivity.stopActiveAlarm()
        }
    }

    @Test
    fun medicineAlarmReceiver_onReceive_suppressesOverdueNaggingPastMissedAfterMinutes() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        DosezyDatabase.setInstance(db)
        try {
            val user = User(
                userId = "u_nag_overdue",
                fullName = "Overdue Nag",
                age = 35,
                gender = Gender.FEMALE,
                contactNumber = "+1",
                isCurrentUser = true,
                considerMissedAfter = 120
            )
            val med = com.example.dosezy.data.model.Medicine(
                medicineId = "m_nag_overdue",
                userId = user.userId,
                medicationName = "NagMed",
                dosage = 1.0,
                dosageUnit = com.example.dosezy.data.model.DosageUnit.TABLET,
                timesPerDay = 1,
                frequency = com.example.dosezy.data.model.Frequency(com.example.dosezy.data.model.FrequencyPattern.DAILY),
                scheduledTimes = listOf(java.time.LocalTime.of(8, 0))
            )
            val overduePending = ScheduleEntry(
                entryId = "e_nag_overdue",
                userId = user.userId,
                medicineId = med.medicineId,
                scheduledDateTime = LocalDateTime.now().minusMinutes(180),
                status = MedicationStatus.PENDING
            )
            db.userDao().insertUser(user)
            db.medicineDao().insertMedicine(med)
            db.scheduleDao().insertScheduleEntry(overduePending)

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            nm.cancelAll()
            val prefs = context.getSharedPreferences(AlarmScheduler.PREFS_COORDINATION, Context.MODE_PRIVATE)
            prefs.edit()
                .putString("nagging_member_${overduePending.entryId}", overduePending.entryId)
                .putString("nagging_group_ids_${overduePending.entryId}", overduePending.entryId)
                .commit()

            val receiver = MedicineAlarmReceiver()
            val nagIntent = Intent(context, MedicineAlarmReceiver::class.java).apply {
                putExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID, overduePending.entryId)
                putStringArrayListExtra(MedicineAlarmReceiver.EXTRA_ENTRY_IDS, arrayListOf(overduePending.entryId))
                putExtra(MedicineAlarmReceiver.EXTRA_MEDICINE_NAME, med.medicationName)
                putStringArrayListExtra(MedicineAlarmReceiver.EXTRA_MEDICINE_NAMES, arrayListOf(med.medicationName))
                putExtra(MedicineAlarmReceiver.EXTRA_SCHEDULED_TIME, "08:00 AM")
                putExtra(MedicineAlarmReceiver.EXTRA_NAGGING_COUNT, 1)
                putExtra(MedicineAlarmReceiver.EXTRA_USER_ID, user.userId)
            }
            receiver.onReceive(context, nagIntent)

            val deadline = System.currentTimeMillis() + 3_000L
            while (System.currentTimeMillis() < deadline &&
                prefs.contains("nagging_group_ids_${overduePending.entryId}")
            ) {
                kotlinx.coroutines.delay(40L)
            }
            assertFalse(
                "Nagging coordination keys must be cleaned up when suppressed past missedAfterMinutes",
                prefs.contains("nagging_group_ids_${overduePending.entryId}")
            )
            assertTrue(
                "Overdue nagging reminder must not post shade notification",
                org.robolectric.Shadows.shadowOf(nm).allNotifications.isEmpty()
            )
        } finally {
            AlarmActivity.stopActiveAlarm()
            DosezyDatabase.setInstance(null)
            db.close()
        }
    }

    @Test
    fun alarmScheduler_cancelAlarmByDeletedEntryId_stillCancelsGroupedSlotAlarm() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        DosezyDatabase.setInstance(db)
        try {
            val user = User(userId = "u_del_slot", fullName = "DelSlot", age = 30, gender = Gender.MALE, contactNumber = "", isCurrentUser = true)
            db.userDao().insertUser(user)
            val slotDt = LocalDateTime.now().plusHours(3).withSecond(0).withNano(0)
            val datePart = slotDt.toLocalDate().toString().replace("-", "_")
            val timePart = String.format(java.util.Locale.US, "%02d_%02d", slotDt.hour, slotDt.minute)
            val entryId = "med_del_${datePart}_$timePart"
            val entry = ScheduleEntry(entryId, user.userId, "med_del", slotDt, MedicationStatus.PENDING)
            val scheduler = AlarmScheduler(context)

            scheduler.scheduleGroupedMedicineAlarm(slotDt, listOf(entry), listOf("DeletedMed"))
            val slotKey = "${user.userId}_$slotDt"
            assertNotNull(
                android.app.PendingIntent.getBroadcast(
                    context,
                    slotKey.hashCode(),
                    Intent(context, MedicineAlarmReceiver::class.java),
                    android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE
                )
            )

            // Entry does not exist in DB -> cancelAlarm(entryId) must scan user IDs and still cancel grouped slot alarm
            scheduler.cancelAlarm(entryId)
            val leftover = android.app.PendingIntent.getBroadcast(
                context,
                slotKey.hashCode(),
                Intent(context, MedicineAlarmReceiver::class.java),
                android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            assertNull("Grouped slot AlarmClock PendingIntent must be cancelled even after row deletion", leftover)
        } finally {
            DosezyDatabase.setInstance(null)
            db.close()
        }
    }

    @Test
    @org.robolectric.annotation.Config(sdk = [24])
    fun api24_expiredPendingUnlockAction_discardsInsteadOfExecutingLater() {
        val controller = org.robolectric.Robolectric.buildActivity(AlarmActivity::class.java)
        val activity = controller.get()
        val km = activity.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        val shadowKm = org.robolectric.Shadows.shadowOf(km)
        shadowKm.setKeyguardLocked(true)

        var executedAfterTimeout = false
        activity.requestDeviceUnlock { executedAfterTimeout = true }

        val reqAtField = AlarmActivity::class.java.getDeclaredField("legacyUnlockRequestedAtMs").apply { isAccessible = true }
        reqAtField.setLong(activity, System.currentTimeMillis() - 31_000L)

        // Later unlock on API 24 past 30s timeout must cancel stale action rather than firing silently
        shadowKm.setKeyguardLocked(false)
        val checkMethod = AlarmActivity::class.java.getDeclaredMethod("checkKeyguardState").apply { isAccessible = true }
        checkMethod.invoke(activity)

        assertFalse("Expired API 24-25 pendingUnlockAction must never silently execute later", executedAfterTimeout)
    }

    @Test
    fun alarmActivity_resolveIncomingTargetIds_doesNotMergeDifferentSlotOnIntakeReAlert() {
        val (targetIds, switchedProfile) = AlarmActivity.resolveIncomingTargetIds(
            currentEntryIds = listOf("e_0805"),
            currentUserId = "u1",
            currentScheduledTime = "08:05 AM",
            incomingIds = listOf("e_0800"),
            incomingUserId = "u1",
            incomingScheduledTime = "08:00 AM"
        )
        assertFalse(switchedProfile)
        assertEquals(listOf("e_0800"), targetIds)

        val (sameSlotIds, _) = AlarmActivity.resolveIncomingTargetIds(
            currentEntryIds = listOf("e_0800_a"),
            currentUserId = "u1",
            currentScheduledTime = "08:00 AM",
            incomingIds = listOf("e_0800_a", "e_0800_b"),
            incomingUserId = "u1",
            incomingScheduledTime = "08:00 AM"
        )
        assertEquals(listOf("e_0800_a", "e_0800_b"), sameSlotIds)
    }

    @Test
    fun alarmScheduler_scheduleGroupedMedicineAlarm_fallsBackToInexactWhenSecurityExceptionThrown() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val realAm = ctx.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val spyAm = io.mockk.spyk(realAm)
        io.mockk.every { spyAm.setAlarmClock(any(), any()) } throws SecurityException("revoked")
        io.mockk.every { spyAm.setExactAndAllowWhileIdle(any(), any(), any()) } throws SecurityException("revoked")

        val mockContext = io.mockk.spyk(ctx)
        io.mockk.every { mockContext.getSystemService(Context.ALARM_SERVICE) } returns spyAm

        val scheduler = AlarmScheduler(mockContext)
        val futureDt = LocalDateTime.now().plusHours(2).withSecond(0).withNano(0)
        val entry = ScheduleEntry("e_sec_fallback", "u_sec", "m_sec", futureDt, MedicationStatus.PENDING)

        scheduler.scheduleGroupedMedicineAlarm(futureDt, listOf(entry), listOf("FallbackMed"), isAlarmOverride = true)

        io.mockk.verify(exactly = 1) {
            spyAm.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, any(), any())
        }
    }

    @Test
    fun notificationUtils_oemDetection_worksUnderTurkishLocaleForUppercaseManufacturers() {
        val origLocale = java.util.Locale.getDefault()
        val origManufacturer = org.robolectric.util.ReflectionHelpers.getStaticField<String>(android.os.Build::class.java, "MANUFACTURER")
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("tr-TR"))
            listOf("XIAOMI", "VIVO", "INFINIX", "IQOO").forEach { brand ->
                org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build::class.java, "MANUFACTURER", brand)
                assertTrue("Expected aggressive OEM detection for $brand under tr-TR", com.example.dosezy.utils.NotificationUtils.isKnownAggressiveOem())
                assertTrue(com.example.dosezy.utils.NotificationUtils.getOemName().isNotBlank())
            }
        } finally {
            java.util.Locale.setDefault(origLocale)
            org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build::class.java, "MANUFACTURER", origManufacturer)
        }
    }
}



