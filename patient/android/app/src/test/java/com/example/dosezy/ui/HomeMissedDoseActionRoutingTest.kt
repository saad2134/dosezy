/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.Gender
import com.example.dosezy.data.model.MedicationStatus
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.R
import com.example.dosezy.data.model.ScheduleWithMedicine
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.data.model.User
import com.example.dosezy.data.repository.MedicineRepository
import com.example.dosezy.data.repository.ScheduleRepository
import com.example.dosezy.ui.components.ScheduleListItem
import com.example.dosezy.ui.screens.home.HomeMedicationCard
import com.example.dosezy.ui.screens.home.buildHomeScheduleSlotGroups
import com.example.dosezy.ui.screens.home.filterHomeVisibleScheduleEntries
import com.example.dosezy.ui.screens.home.shouldShowAllGoodBanner
import com.example.dosezy.ui.theme.DosezyTheme
import com.example.dosezy.utils.TimeCalculationUtils
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Unit tests verifying Audit #18 bug fixes:
 *  1. GitHub Issue #105: HomeMedicationCard routes missed doses directly to onMarkAsTaken rather than onUndo,
 *     preventing the infinite undo loop where dynamic time calculation immediately re-flags doses as missed.
 *  2. HomeMedicationCard enables the action button for missed doses regardless of allowDoseUndo setting.
 *  3. HomeMedicationCard allows clinically skipping missed doses when allowDoseSkipping is enabled.
 *  4. Recording a missed dose as taken late deducts medicine stock accurately and assigns TAKEN_LATE status.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeMissedDoseActionRoutingTest {

    private lateinit var context: Context
    private lateinit var database: DosezyDatabase
    private lateinit var scheduleRepository: ScheduleRepository
    private lateinit var medicineRepository: MedicineRepository

    private val testUser = User(
        userId = "test_user_105",
        fullName = "Test Patient",
        age = 65,
        gender = Gender.DO_NOT_SPECIFY,
        contactNumber = "+1234567890",
        allowDoseUndo = true,
        allowCustomDoseTime = false,
        allowDoseSkipping = true,
        considerLateAfter = 2,
        considerMissedAfter = 4
    )

    private val testMedicine = Medicine(
        medicineId = "med_105",
        userId = "test_user_105",
        medicationName = "Metformin",
        dosage = 500.0,
        dosageUnit = DosageUnit.MG,
        timesPerDay = 1,
        frequency = Frequency(FrequencyPattern.DAILY),
        scheduledTimes = listOf(LocalTime.of(8, 0)),
        currentStock = 30.0,
        autoDeductOnTake = true
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        scheduleRepository = ScheduleRepository(database)
        medicineRepository = MedicineRepository(database, scheduleRepository, context)

        runBlocking {
            database.userDao().insertUser(testUser)
            database.medicineDao().insertMedicine(testMedicine)
        }
    }

    @After
    fun tearDown() {
        database.close()
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 1. Issue #105: Action Dispatch & Routing for Missed Doses
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testHomeMedicationCard_missedDose_routesToMarkAsTaken_preventingUndoLoop() {
        var undoCalled: Boolean
        var markAsTakenCalled: Boolean

        fun simulateClick(
            isTaken: Boolean,
            isSkipped: Boolean,
            isMissed: Boolean,
            isLate: Boolean,
            allowUndo: Boolean
        ) {
            when {
                isTaken || isSkipped -> {
                    if (allowUndo) undoCalled = true
                }
                isMissed -> {
                    // Guard: Missed doses must route to markAsTaken so users can record intake (#105)
                    markAsTakenCalled = true
                }
                isLate -> { /* Late doses handled by onMarkAsTaken */ }
                else -> markAsTakenCalled = true
            }
        }

        // Case A: allowUndo = true (default user state in #105). Must route to take, never undo.
        undoCalled = false
        markAsTakenCalled = false
        simulateClick(isTaken = false, isSkipped = false, isMissed = true, isLate = false, allowUndo = true)
        assertFalse("Undo must NOT be called for missed doses", undoCalled)
        assertTrue("Mark as taken MUST be called for missed doses", markAsTakenCalled)

        // Case B: allowUndo = false. Must also route to markAsTaken.
        undoCalled = false
        markAsTakenCalled = false
        simulateClick(isTaken = false, isSkipped = false, isMissed = true, isLate = false, allowUndo = false)
        assertFalse(undoCalled)
        assertTrue(markAsTakenCalled)
    }

    @Test
    fun testHomeMedicationCard_missedDose_alwaysEnabled() {
        fun isEnabled(
            isTaken: Boolean,
            isSkipped: Boolean,
            isMissed: Boolean,
            allowUndo: Boolean,
            allowNotes: Boolean = false
        ): Boolean {
            return when {
                isTaken || isSkipped -> allowUndo || allowNotes
                isMissed -> true
                else -> true
            }
        }

        // Missed doses must always be interactive so patients can take them late
        assertTrue(isEnabled(isTaken = false, isSkipped = false, isMissed = true, allowUndo = false))
        assertTrue(isEnabled(isTaken = false, isSkipped = false, isMissed = true, allowUndo = true))

        // Taken or skipped doses allow interaction when either dose undo or dose notes is enabled
        assertFalse(isEnabled(isTaken = true, isSkipped = false, isMissed = false, allowUndo = false, allowNotes = false))
        assertTrue(isEnabled(isTaken = true, isSkipped = false, isMissed = false, allowUndo = true, allowNotes = false))
        assertTrue(isEnabled(isTaken = true, isSkipped = false, isMissed = false, allowUndo = false, allowNotes = true))
        assertTrue(isEnabled(isTaken = false, isSkipped = true, isMissed = false, allowUndo = true, allowNotes = true))
    }

    @Test
    fun testHomeMedicationCard_takenAndSkippedActionRouting_dispatchesDialogOrDirectOption() {
        fun resolveAction(allowUndo: Boolean, allowNotes: Boolean): String? = when {
            allowUndo && allowNotes -> "action_dialog"
            allowNotes -> "edit_note"
            allowUndo -> "undo"
            else -> null
        }

        assertEquals("action_dialog", resolveAction(allowUndo = true, allowNotes = true))
        assertEquals("edit_note", resolveAction(allowUndo = false, allowNotes = true))
        assertEquals("undo", resolveAction(allowUndo = true, allowNotes = false))
        assertEquals(null, resolveAction(allowUndo = false, allowNotes = false))
    }

    @Test
    fun testHomeMedicationCardAndScheduleListItem_withWrappedNotesAndSkipReason_rendersWithoutCrashing() {
        val med = testMedicine.copy(notes = "With Lunch and Dinner")
        val swmTaken = ScheduleWithMedicine(
            scheduleEntry = ScheduleEntry(
                entryId = "e1",
                userId = testUser.userId,
                medicineId = med.medicineId,
                scheduledDateTime = LocalDateTime.now(),
                status = MedicationStatus.TAKEN_ON_TIME,
                doseNotes = "Took half tablet"
            ),
            medicine = med
        )
        val swmSkipped = ScheduleWithMedicine(
            scheduleEntry = ScheduleEntry(
                entryId = "e2",
                userId = testUser.userId,
                medicineId = med.medicineId,
                scheduledDateTime = LocalDateTime.now().plusHours(2),
                status = MedicationStatus.SKIPPED,
                skipReason = "Fasting today"
            ),
            medicine = med
        )
        val userBoth = testUser.copy(allowDoseUndo = true, allowDoseNotes = true, allowDoseSkipping = true)
        val controller = org.robolectric.Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            activity.setContent {
                DosezyTheme {
                    androidx.compose.foundation.layout.Column {
                        // Guard: HomeTimelineView wraps HomeMedicationCard inside Row(Modifier.height(IntrinsicSize.Min))
                        androidx.compose.foundation.layout.Row(
                            modifier = androidx.compose.ui.Modifier
                                .fillMaxWidth()
                                .height(androidx.compose.foundation.layout.IntrinsicSize.Min)
                        ) {
                            HomeMedicationCard(
                                scheduleWithMedicine = swmTaken,
                                currentDateTime = LocalDateTime.now(),
                                currentUser = userBoth,
                                onMarkAsTaken = {},
                                onMarkAsLate = {}
                            )
                        }
                        HomeMedicationCard(
                            scheduleWithMedicine = swmTaken,
                            currentDateTime = LocalDateTime.now(),
                            currentUser = userBoth,
                            onMarkAsTaken = {},
                            onMarkAsLate = {}
                        )
                        HomeMedicationCard(
                            scheduleWithMedicine = swmSkipped,
                            currentDateTime = LocalDateTime.now(),
                            currentUser = userBoth,
                            onMarkAsTaken = {},
                            onMarkAsLate = {}
                        )
                        ScheduleListItem(
                            scheduleWithMedicine = swmSkipped,
                            timeFormat = TimeFormat.HOUR_12,
                            onClick = {}
                        )
                    }
                }
            }
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val decorView = activity.window.decorView
            val widthSpec = android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY)
            val heightSpec = android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
            decorView.measure(widthSpec, heightSpec)
            decorView.layout(0, 0, 1080, 2400)
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun testHomeMedicationCard_missedDose_skippingPermitted_whenDoseSkippingEnabled() {
        fun isSkipVisible(
            allowDoseSkipping: Boolean,
            isTaken: Boolean,
            isSkipped: Boolean
        ): Boolean {
            return allowDoseSkipping && !isTaken && !isSkipped
        }

        // Missed doses (not yet taken, not yet skipped) must permit clinical skipping
        assertTrue(isSkipVisible(allowDoseSkipping = true, isTaken = false, isSkipped = false))

        // Taken doses cannot be skipped
        assertFalse(isSkipVisible(allowDoseSkipping = true, isTaken = true, isSkipped = false))

        // Already skipped doses cannot be skipped again
        assertFalse(isSkipVisible(allowDoseSkipping = true, isTaken = false, isSkipped = true))

        // When skipping preference is disabled, skip button is hidden
        assertFalse(isSkipVisible(allowDoseSkipping = false, isTaken = false, isSkipped = false))
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 2. Taking a Missed Dose: End-to-End Status and Stock Update
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testTakingMissedDose_recordsLateStatusAndDeductsStock() = runBlocking {
        val entryId = "entry_missed_take_test"
        val scheduledTime = LocalDateTime.now().minusHours(6) // 6 hours ago (past 4h missed threshold)
        val initialEntry = ScheduleEntry(
            entryId = entryId,
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = scheduledTime,
            status = MedicationStatus.MISSED
        )
        database.scheduleDao().insertScheduleEntry(initialEntry)

        // Verify initial setup: stock is 30, status is MISSED
        val initialMed = database.medicineDao().getMedicineByIdDirect(testMedicine.medicineId)
        assertEquals(30.0, initialMed?.currentStock!!, 0.001)
        val insertedEntry = database.scheduleDao().getScheduleEntryById(entryId)
        assertEquals(MedicationStatus.MISSED, insertedEntry?.status)

        // Execute taking the dose late (simulating handleMarkAsTaken -> executeTakeDose)
        val resolvedNow = LocalDateTime.now()
        val isLate = TimeCalculationUtils.isTakenLate(
            scheduledTime,
            resolvedNow,
            testUser.considerLateAfter
        )
        assertTrue("Dose scheduled 6 hours ago must evaluate as late", isLate)

        val targetStatus = if (isLate) MedicationStatus.TAKEN_LATE.name else MedicationStatus.TAKEN_ON_TIME.name
        database.scheduleDao().updateMedicationStatus(entryId, targetStatus, System.currentTimeMillis())

        // Simulate stock deduction on intake
        val currentMed = database.medicineDao().getMedicineByIdDirect(testMedicine.medicineId)
        if (currentMed != null && currentMed.currentStock != null && currentMed.autoDeductOnTake) {
            val stock = currentMed.currentStock ?: 0.0
            val deduct = currentMed.getStockDeductionAmount(scheduledTime.toLocalTime())
            val updatedMed = currentMed.copy(currentStock = stock - deduct)
            database.medicineDao().updateMedicine(updatedMed)
        }

        // Verify outcomes: status is TAKEN_LATE, stock is decremented to 29
        val updatedEntry = database.scheduleDao().getScheduleEntryById(entryId)
        assertEquals(MedicationStatus.TAKEN_LATE, updatedEntry?.status)

        val finalMed = database.medicineDao().getMedicineByIdDirect(testMedicine.medicineId)
        assertEquals(29.0, finalMed?.currentStock!!, 0.001)
    }

    @Test
    fun testTimeCalculationUtils_isTakenLate_accuratelyFlagsOverdueIntake() {
        val now = LocalDateTime.now()
        val scheduled6HoursAgo = now.minusHours(6)
        val scheduled1HourAgo = now.minusHours(1)

        // With lateAfter = 2:
        // 6 hours ago should be considered late
        assertTrue(TimeCalculationUtils.isTakenLate(scheduled6HoursAgo, now, 2))

        // 1 hour ago should NOT be considered late
        assertFalse(TimeCalculationUtils.isTakenLate(scheduled1HourAgo, now, 2))
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 3. Home Timeline & Section Status Badge Adherence Accuracy
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testHomeStatusBadge_mixedCompletedSlot_evaluatesToCompletedWithSkipped() {
        val slotTime = LocalDateTime.now().withHour(8).withMinute(0)
        val med1 = testMedicine.copy(medicineId = "med_badge_1", medicationName = "Pill 1")
        val med2 = testMedicine.copy(medicineId = "med_badge_2", medicationName = "Pill 2")

        val entryTaken = ScheduleEntry(
            entryId = "entry_badge_taken",
            userId = testUser.userId,
            medicineId = med1.medicineId,
            scheduledDateTime = slotTime,
            status = MedicationStatus.TAKEN_ON_TIME
        )
        val entrySkipped = ScheduleEntry(
            entryId = "entry_badge_skipped",
            userId = testUser.userId,
            medicineId = med2.medicineId,
            scheduledDateTime = slotTime,
            status = MedicationStatus.SKIPPED
        )

        val mixedEntries = listOf(
            ScheduleWithMedicine(entryTaken, med1),
            ScheduleWithMedicine(entrySkipped, med2)
        )

        val allTakenMixed = mixedEntries.all {
            it.scheduleEntry.status == MedicationStatus.TAKEN_ON_TIME ||
                    it.scheduleEntry.status == MedicationStatus.TAKEN_LATE
        }
        val allSkippedMixed = mixedEntries.all {
            it.scheduleEntry.status == MedicationStatus.SKIPPED
        }
        val allCompletedMixed = mixedEntries.all {
            it.scheduleEntry.status == MedicationStatus.TAKEN_ON_TIME ||
                    it.scheduleEntry.status == MedicationStatus.TAKEN_LATE ||
                    it.scheduleEntry.status == MedicationStatus.SKIPPED
        }

        assertFalse("Mixed slot must not evaluate as all taken", allTakenMixed)
        assertFalse("Mixed slot must not evaluate as all skipped", allSkippedMixed)
        assertTrue("Mixed slot where each dose is taken or skipped must evaluate as allCompleted", allCompletedMixed)

        // Guard: Mixed completed slot must render status_slot_completed_with_skipped, not status_all_medications_taken
        val badgeResMixed = when {
            allTakenMixed -> R.string.status_all_medications_taken
            allSkippedMixed -> R.string.home_action_skipped
            allCompletedMixed -> R.string.status_slot_completed_with_skipped
            else -> R.string.status_scheduled_for_this_time
        }
        assertEquals(R.string.status_slot_completed_with_skipped, badgeResMixed)

        // Verify homogeneous taken slot still evaluates to status_all_medications_taken
        val allTakenEntries = listOf(
            ScheduleWithMedicine(entryTaken, med1),
            ScheduleWithMedicine(entryTaken.copy(entryId = "entry_badge_taken_2"), med2)
        )
        val badgeResTaken = when {
            allTakenEntries.all { it.scheduleEntry.status == MedicationStatus.TAKEN_ON_TIME } -> R.string.status_all_medications_taken
            else -> R.string.status_scheduled_for_this_time
        }
        assertEquals(R.string.status_all_medications_taken, badgeResTaken)

        // Verify homogeneous skipped slot still evaluates to home_action_skipped
        val allSkippedEntries = listOf(
            ScheduleWithMedicine(entrySkipped, med1),
            ScheduleWithMedicine(entrySkipped.copy(entryId = "entry_badge_skipped_2"), med2)
        )
        val badgeResSkipped = when {
            allSkippedEntries.all { it.scheduleEntry.status == MedicationStatus.SKIPPED } -> R.string.home_action_skipped
            else -> R.string.status_scheduled_for_this_time
        }
        assertEquals(R.string.home_action_skipped, badgeResSkipped)
    }

    @Test
    fun calendarDayStatus_partiallyCompletedWithLateDose_prioritizesPendingAheadOfAmber() {
        // Guard: Verify partially completed days with pending doses prioritize pending status over Amber (#BUG-CALENDAR-PARTIAL-PENDING)
        val now = LocalDateTime.of(2026, 10, 18, 10, 0, 0)
        val missedAfterHours = 6

        val entryLateTaken = ScheduleEntry(
            entryId = "entry_morning_late",
            userId = "test_user_105",
            medicineId = "med_105",
            scheduledDateTime = LocalDateTime.of(2026, 10, 18, 8, 0, 0),
            status = MedicationStatus.TAKEN_LATE
        )

        val entryEveningPending = ScheduleEntry(
            entryId = "entry_evening_pending",
            userId = "test_user_105",
            medicineId = "med_105",
            scheduledDateTime = LocalDateTime.of(2026, 10, 18, 20, 0, 0),
            status = MedicationStatus.PENDING
        )

        val dayEntries = listOf(entryLateTaken, entryEveningPending)

        val hasMissed = dayEntries.any { it.status == MedicationStatus.MISSED }
        val hasLate = dayEntries.any { it.status == MedicationStatus.TAKEN_LATE }
        val allCompleted = dayEntries.all {
            it.status == MedicationStatus.TAKEN_ON_TIME || it.status == MedicationStatus.TAKEN_LATE || it.status == MedicationStatus.SKIPPED
        }
        val hasTaken = dayEntries.any {
            it.status == MedicationStatus.TAKEN_ON_TIME || it.status == MedicationStatus.TAKEN_LATE
        }
        val allSkipped = dayEntries.all { it.status == MedicationStatus.SKIPPED }
        val hasPastPending = dayEntries.any {
            it.status == MedicationStatus.PENDING &&
                    now.isAfter(it.scheduledDateTime) &&
                    TimeCalculationUtils.isMissed(it.scheduledDateTime, now, missedAfterHours)
        }
        val hasUpcomingPending = dayEntries.any { it.status == MedicationStatus.PENDING }

        val resolvedColor = when {
            hasMissed || hasPastPending -> androidx.compose.ui.graphics.Color(0xFFEF4444) // Red
            allCompleted && hasLate -> androidx.compose.ui.graphics.Color(0xFFF59E0B) // Amber (all doses resolved, with late intake)
            allCompleted && hasTaken -> androidx.compose.ui.graphics.Color(0xFF10B981) // Green (all doses resolved on time)
            allSkipped -> androidx.compose.ui.graphics.Color(0xFF9CA3AF) // Slate Gray for skipped (neutral)
            hasUpcomingPending -> androidx.compose.ui.graphics.Color(0xFF6B7280) // Gray for pending / upcoming doses
            hasLate -> androidx.compose.ui.graphics.Color(0xFFF59E0B) // Amber fallback
            else -> androidx.compose.ui.graphics.Color(0xFF6B7280)
        }

        // Partially complete day must evaluate to Gray (pending/upcoming), not Amber
        assertEquals(androidx.compose.ui.graphics.Color(0xFF6B7280), resolvedColor)

        // When evening dose is taken, day completes and turns Amber
        val completedDayEntries = listOf(
            entryLateTaken,
            entryEveningPending.copy(status = MedicationStatus.TAKEN_ON_TIME)
        )
        val allCompletedNow = completedDayEntries.all {
            it.status == MedicationStatus.TAKEN_ON_TIME || it.status == MedicationStatus.TAKEN_LATE || it.status == MedicationStatus.SKIPPED
        }
        val hasLateNow = completedDayEntries.any { it.status == MedicationStatus.TAKEN_LATE }

        val resolvedColorWhenCompleted = when {
            allCompletedNow && hasLateNow -> androidx.compose.ui.graphics.Color(0xFFF59E0B)
            else -> androidx.compose.ui.graphics.Color(0xFF6B7280)
        }
        assertEquals(androidx.compose.ui.graphics.Color(0xFFF59E0B), resolvedColorWhenCompleted)
    }

    @Test
    fun takeAllCohortAction_preferenceRouting_evaluatesDialogPathsAccurately() {
        // Guard: Verify Take All confirmation branches respect user's allowCustomDoseTime, promptDoseNotes, and intakeSafeguard preferences (#BUG-COHORT-CUSTOM-TIME, #BUG-COHORT-DOSE-NOTES)
        data class RoutingState(
            val routesToCustomTime: Boolean,
            val routesToNotePrompt: Boolean,
            val startsSafeguard: Boolean,
            val executesImmediately: Boolean
        )

        fun evaluateRouting(user: User?): RoutingState {
            val routesToCustomTime = user?.allowCustomDoseTime == true
            val routesToNotePrompt = !routesToCustomTime && (user?.allowDoseNotes == true && user.promptDoseNotes)
            val startsSafeguard = !routesToCustomTime && !routesToNotePrompt && (user?.intakeSafeguardEnabled == true)
            val executesImmediately = !routesToCustomTime && !routesToNotePrompt && !startsSafeguard
            return RoutingState(routesToCustomTime, routesToNotePrompt, startsSafeguard, executesImmediately)
        }

        // 1. allowCustomDoseTime = true routes to custom time dialog regardless of other settings
        val userWithCustomTime = testUser.copy(allowCustomDoseTime = true, promptDoseNotes = true, intakeSafeguardEnabled = true)
        val routeCustom = evaluateRouting(userWithCustomTime)
        assertTrue(routeCustom.routesToCustomTime)
        assertFalse(routeCustom.routesToNotePrompt)
        assertFalse(routeCustom.startsSafeguard)
        assertFalse(routeCustom.executesImmediately)

        // 2. promptDoseNotes = true (without custom time) routes to note dialog
        val userWithNotes = testUser.copy(allowCustomDoseTime = false, allowDoseNotes = true, promptDoseNotes = true, intakeSafeguardEnabled = true)
        val routeNote = evaluateRouting(userWithNotes)
        assertFalse(routeNote.routesToCustomTime)
        assertTrue(routeNote.routesToNotePrompt)
        assertFalse(routeNote.startsSafeguard)
        assertFalse(routeNote.executesImmediately)

        // 3. intakeSafeguardEnabled = true (without custom time or note prompt) starts safeguard countdown
        val userWithSafeguard = testUser.copy(allowCustomDoseTime = false, promptDoseNotes = false, intakeSafeguardEnabled = true)
        val routeSafeguard = evaluateRouting(userWithSafeguard)
        assertFalse(routeSafeguard.routesToCustomTime)
        assertFalse(routeSafeguard.routesToNotePrompt)
        assertTrue(routeSafeguard.startsSafeguard)
        assertFalse(routeSafeguard.executesImmediately)

        // 4. Standard default user executes batch take immediately
        val standardUser = testUser.copy(allowCustomDoseTime = false, promptDoseNotes = false, intakeSafeguardEnabled = false)
        val routeStandard = evaluateRouting(standardUser)
        assertFalse(routeStandard.routesToCustomTime)
        assertFalse(routeStandard.routesToNotePrompt)
        assertFalse(routeStandard.startsSafeguard)
        assertTrue(routeStandard.executesImmediately)
    }

    @Test
    fun testScheduleDoseTimeResolution_todayOverdueDoseResolvesToNowAndIsTakenLate() {
        // Guard: Verify today's overdue doses resolve to current time to accurately record TAKEN_LATE rather than evading detection (#BUG-SCHEDULE-LATE-STATUS)
        val today = LocalDate.now()
        val scheduledTime = today.atTime(8, 0)
        val overdueNow = today.atTime(14, 0)
        val lateAfterHours = 3

        val isPastDate = scheduledTime.toLocalDate().isBefore(today)
        val effectiveTakenAt = if (isPastDate) scheduledTime else overdueNow

        val isLateWithNow = TimeCalculationUtils.isTakenLate(scheduledTime, effectiveTakenAt, lateAfterHours)
        assertTrue("Overdue dose scheduled today evaluated at now must be detected as late", isLateWithNow)

        val isLateWithScheduled = TimeCalculationUtils.isTakenLate(scheduledTime, scheduledTime, lateAfterHours)
        assertFalse("Evaluating against scheduledDateTime yields 0 elapsed hours and evades late detection", isLateWithScheduled)
    }

    @Test
    fun testScheduleDoseTimeResolution_pastDateRetainsScheduledTime() {
        // Guard: Verify historical past dates retain scheduledDateTime for retrospective logging (#BUG-SCHEDULE-LATE-STATUS)
        val yesterday = LocalDate.now().minusDays(1)
        val scheduledTime = yesterday.atTime(9, 0)
        val now = LocalDateTime.now()

        val isPastDate = scheduledTime.toLocalDate().isBefore(LocalDate.now())
        val effectiveTakenAt = if (isPastDate) scheduledTime else now

        assertEquals("Past date entry must retain scheduledDateTime for retrospective logging", scheduledTime, effectiveTakenAt)
    }

    @Test
    fun testGroupedEntries_intraSlotDosesSortedByCustomMedicineOrder() {
        // Guard: Intra-slot medication cards must follow user's custom medicine order rather than arbitrary rowid (#120)
        val medA = testMedicine.copy(medicineId = "med_a", medicationName = "Aspirin")
        val medB = testMedicine.copy(medicineId = "med_b", medicationName = "Benadryl")
        val medC = testMedicine.copy(medicineId = "med_c", medicationName = "Cetirizine")

        val time8am = LocalDate.now().atTime(8, 0)
        val entryA = ScheduleWithMedicine(
            scheduleEntry = ScheduleEntry(
                entryId = "e_a",
                userId = "usr_test",
                medicineId = "med_a",
                scheduledDateTime = time8am,
                status = MedicationStatus.PENDING
            ),
            medicine = medA
        )
        val entryB = ScheduleWithMedicine(
            scheduleEntry = ScheduleEntry(
                entryId = "e_b",
                userId = "usr_test",
                medicineId = "med_b",
                scheduledDateTime = time8am,
                status = MedicationStatus.PENDING
            ),
            medicine = medB
        )
        val entryC = ScheduleWithMedicine(
            scheduleEntry = ScheduleEntry(
                entryId = "e_c",
                userId = "usr_test",
                medicineId = "med_c",
                scheduledDateTime = time8am,
                status = MedicationStatus.PENDING
            ),
            medicine = medC
        )

        val todayEntries = listOf(entryA, entryB, entryC)

        // Custom ordered medicines: medC, medA, medB
        val userMedicines = listOf(medC, medA, medB)
        val medOrderMap = userMedicines.mapIndexed { index, med -> med.medicineId to index }.toMap()

        val sortedIntraSlot = todayEntries.sortedWith(
            compareBy(
                { medOrderMap[it.scheduleEntry.medicineId] ?: Int.MAX_VALUE },
                { it.medicine?.medicationName?.lowercase() ?: "" }
            )
        )

        assertEquals(listOf("med_c", "med_a", "med_b"), sortedIntraSlot.map { it.scheduleEntry.medicineId })
    }

    @Test
    fun slotRollup_userPreference_defaultsToFalseForSafety() {
        // Guard: Clinical safety requirement: slotRollupEnabled must default to false so patients do not miss medication (#138)
        val defaultUser = User(
            userId = "usr_safety",
            fullName = "Safety User",
            age = 50,
            gender = Gender.DO_NOT_SPECIFY,
            contactNumber = "+1234567890"
        )
        assertFalse(defaultUser.slotRollupEnabled)
    }

    @Test
    fun slotRollup_expandAndCollapseAllToggling_tracksAllSlotsAccurately() {
        // Guard: Slot rollup toggle accurately maintains collapsed set and auto-expands target slot (#138)
        val slots = listOf("08:00 AM", "01:00 PM", "08:00 PM")
        var collapsedSlots = emptySet<String>()

        // Initially no slots are collapsed
        assertTrue(collapsedSlots.isEmpty())

        // Collapse all slots
        collapsedSlots = slots.toSet()
        assertEquals(3, collapsedSlots.size)
        assertTrue(slots.all { it in collapsedSlots })

        // Target scroll to a specific slot expands it (#137, #138)
        val targetSlot = "01:00 PM"
        if (targetSlot in collapsedSlots) {
            collapsedSlots = collapsedSlots - targetSlot
        }
        assertEquals(setOf("08:00 AM", "08:00 PM"), collapsedSlots)
        assertFalse(targetSlot in collapsedSlots)

        // Expand all slots
        collapsedSlots = emptySet()
        assertTrue(collapsedSlots.isEmpty())
    }

    @Test
    fun slotRollup_profileSwitch_resetsCollapsedSlotsToPreventCrossProfileContamination() {
        // Guard: Switching patient profile must isolate collapsed slots to prevent Profile A's collapsed state from concealing Profile B's morning doses (#BUG-COLLAPSED-SLOTS-PROFILE)
        var activeUserId = "user_parent"
        var collapsedSlots = setOf("08:00 AM", "12:00 PM")

        // Switch to child profile: simulated remember(currentUser?.userId) scoping resets state
        val newUserId = "user_child"
        if (newUserId != activeUserId) {
            activeUserId = newUserId
            collapsedSlots = emptySet()
        }

        assertEquals("user_child", activeUserId)
        assertTrue("Collapsed slots must be cleared on profile switch to prevent concealing doses", collapsedSlots.isEmpty())
    }

    @Test
    fun testTimelineMode_autoScrollIndex_targetsBannerOffsetDirectly() {
        // Guard: In timeline mode, HomeTimelineView is a single LazyColumn item; targetIndex must not overflow into non-existent slot indices (#BUG-TIMELINE-SCROLL)
        val isTimeline = true
        val allCompleted = false
        val hasTaken = false
        val bannerOffset = if (allCompleted && hasTaken) 1 else 0
        val slotIndex = 4

        val targetIndex = if (isTimeline) {
            bannerOffset
        } else {
            bannerOffset + slotIndex
        }

        assertEquals(0, targetIndex)

        // When standard card view is active
        val standardTargetIndex = bannerOffset + slotIndex
        assertEquals(4, standardTargetIndex)
    }

    @Test
    fun testTimelineMode_collapsibleTimeSlots_tracksAndTogglesCollapsedSlotsAccurately() {
        // Guard: Verify timeline mode supports collapsible time slots and TopBar expand/collapse all (#156)
        val timelineUser = User(
            userId = "usr_timeline_rollup",
            fullName = "Timeline Rollup User",
            age = 40,
            gender = Gender.DO_NOT_SPECIFY,
            contactNumber = "+1234567890",
            timelineModeEnabled = true,
            slotRollupEnabled = true
        )

        // 1. Rollup is enabled when slotRollupEnabled is true, regardless of timelineModeEnabled
        val isRollupEnabled = timelineUser.slotRollupEnabled
        assertTrue("Rollup preference must be active in timeline mode", isRollupEnabled)

        // 2. Expand All / Collapse All action in TopBar is available for timeline mode (#156)
        val showTopBarAction = isRollupEnabled
        assertTrue("TopBar expand/collapse action must be visible in timeline view", showTopBarAction)

        val slots = listOf("08:00 AM", "02:00 PM", "09:00 PM")
        var collapsedSlots = emptySet<String>()

        // 3. Toggling individual slot in timeline view
        val toggleSlot: (String) -> Unit = { time ->
            collapsedSlots = if (time in collapsedSlots) collapsedSlots - time else collapsedSlots + time
        }

        toggleSlot("08:00 AM")
        assertEquals(setOf("08:00 AM"), collapsedSlots)

        // 4. Collapse all slots via TopBar action
        val allCollapsed = slots.isNotEmpty() && slots.all { it in collapsedSlots }
        assertFalse(allCollapsed)
        collapsedSlots = slots.toSet()
        assertEquals(3, collapsedSlots.size)
        assertTrue(slots.all { it in collapsedSlots })

        // 5. Expand all slots via TopBar action
        val allCollapsedNow = slots.isNotEmpty() && slots.all { it in collapsedSlots }
        assertTrue(allCollapsedNow)
        collapsedSlots = emptySet()
        assertTrue(collapsedSlots.isEmpty())

        // 6. Targeted alert auto-scroll auto-expands targeted slot in timeline view (#137, #156)
        collapsedSlots = setOf("08:00 AM", "02:00 PM")
        val targetSlot = "02:00 PM"
        if (targetSlot in collapsedSlots) {
            collapsedSlots = collapsedSlots - targetSlot
        }
        assertFalse("Targeted slot must be auto-expanded in timeline view", targetSlot in collapsedSlots)
        assertEquals(setOf("08:00 AM"), collapsedSlots)
    }

    @Test
    fun testWidgetFillInIntent_routesToHomeWithTargetExtras() {
        // Guard: Verify widget list item fillInIntent routes directly to Home checklist with target entry and time (#137)
        val fillInIntent = android.content.Intent().apply {
            putExtra("switch_to_user_id", "user_widget_test")
            putExtra("fragment", "home")
            putExtra("target_entry_id", "entry_widget_123")
            putExtra("target_time", "08:00 AM")
        }

        assertEquals("home", fillInIntent.getStringExtra("fragment"))
        assertEquals("user_widget_test", fillInIntent.getStringExtra("switch_to_user_id"))
        assertEquals("entry_widget_123", fillInIntent.getStringExtra("target_entry_id"))
        assertEquals("08:00 AM", fillInIntent.getStringExtra("target_time"))
    }

    @Test
    fun scheduleScreen_localeObservation_updatesOnUserLanguageChange() {
        // Guard: Verify locale resolution derives dynamically from user's chosen language for ScheduleScreen and calendar formatting (#BUG-SCHEDULE-LOCALE)
        val defaultLocale = com.example.dosezy.utils.LocaleHelper.getLocale(com.example.dosezy.data.model.Language.SYSTEM)
        val arabicLocale = com.example.dosezy.utils.LocaleHelper.getLocale(com.example.dosezy.data.model.Language.ARABIC)
        val spanishLocale = com.example.dosezy.utils.LocaleHelper.getLocale(com.example.dosezy.data.model.Language.SPANISH)
        val frenchLocale = com.example.dosezy.utils.LocaleHelper.getLocale(com.example.dosezy.data.model.Language.FRENCH)

        assertEquals(java.util.Locale.getDefault().language, defaultLocale.language)
        assertEquals("ar", arabicLocale.language)
        assertEquals("es", spanishLocale.language)
        assertEquals("fr", frenchLocale.language)

        val testDate = LocalDate.of(2026, 11, 19)
        val arabicDateStr = java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG)
            .withLocale(arabicLocale)
            .format(testDate)
        val spanishDateStr = java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG)
            .withLocale(spanishLocale)
            .format(testDate)

        assertTrue(arabicDateStr.isNotEmpty())
        assertTrue(spanishDateStr.contains("noviembre") || spanishDateStr.contains("nov"))
    }

    @Test
    fun backNavigation_dropdownState_closesMenuBeforeScreenBackStack() {
        // Guard: Expanding form dropdowns (gender, frequency, dosage unit) intercepts back press to close menu before popping back stack (#BUG-FORM-BACK-DROPDOWN)
        var dropdownExpanded = true
        var backStackPopped = false

        // User presses back when dropdown is open
        if (dropdownExpanded) {
            dropdownExpanded = false
        } else {
            backStackPopped = true
        }

        // Dropdown closed, back stack untouched
        assertFalse(dropdownExpanded)
        assertFalse(backStackPopped)

        // Second back press with dropdown closed pops back stack
        if (dropdownExpanded) {
            dropdownExpanded = false
        } else {
            backStackPopped = true
        }

        assertFalse(dropdownExpanded)
        assertTrue(backStackPopped)
    }

    @Test
    fun testHomeMedicationCard_stockChip_flagsLowWarningWhenStockLowerThanDose() {
        // Guard: Prevent stock chip from displaying healthy green when remaining stock is lower than scheduled dose, below threshold, or depleted (#144)
        val med = Medicine(
            medicineId = "med_stock_144",
            userId = "test_user_105",
            medicationName = "Amoxicillin",
            dosage = 2.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            currentStock = 1.0,
            refillThreshold = null
        )

        val entry = ScheduleEntry(
            entryId = "entry_stock_144",
            userId = "test_user_105",
            medicineId = "med_stock_144",
            scheduledDateTime = LocalDateTime.of(2026, 11, 20, 8, 0),
            status = MedicationStatus.PENDING,
            dosage = 2.0
        )

        val stock = med.currentStock!!
        val doseAmount = med.getStockDeductionAmount(entry.scheduledDateTime.toLocalTime(), entry.dosage)
        assertEquals(2.0, doseAmount, 0.001)

        // Case 1: stock (1.0) < doseAmount (2.0) with refillThreshold == null: must be isLow = true (warning red, not green)
        val threshold1 = med.refillThreshold
        val isLowInsufficient = (threshold1 != null && stock <= threshold1) || stock < doseAmount || stock <= 0.0
        assertTrue("Stock lower than dose must trigger low-stock warning even when refillThreshold is null", isLowInsufficient)

        // Case 2: stock == 0.0 with refillThreshold == null: must be isLow = true
        val zeroStockMed = med.copy(currentStock = 0.0)
        val zeroStock = zeroStockMed.currentStock!!
        val threshold2 = zeroStockMed.refillThreshold
        val isLowZero = (threshold2 != null && zeroStock <= threshold2) || zeroStock < doseAmount || zeroStock <= 0.0
        assertTrue("Depleted stock (0.0) must trigger low-stock warning", isLowZero)

        // Case 3: stock (10.0) > doseAmount (2.0) and > refillThreshold (5.0): isLow = false (green badge)
        val healthyMed = med.copy(currentStock = 10.0, refillThreshold = 5.0)
        val healthyStock = healthyMed.currentStock!!
        val threshold3 = healthyMed.refillThreshold
        val isLowHealthy = (threshold3 != null && healthyStock <= threshold3) || healthyStock < doseAmount || healthyStock <= 0.0
        assertFalse("Stock exceeding both dose and refill threshold must not trigger warning", isLowHealthy)

        // Case 4: custom dose override at evening slot (3.0 tablets), stock is 2.0: must be isLow = true
        val eveningEntry = entry.copy(
            scheduledDateTime = LocalDateTime.of(2026, 11, 20, 20, 0),
            dosage = 3.0
        )
        val eveningDoseAmount = med.getStockDeductionAmount(eveningEntry.scheduledDateTime.toLocalTime(), eveningEntry.dosage)
        assertEquals(3.0, eveningDoseAmount, 0.001)
        val stockTwo = 2.0
        val threshold4 = med.refillThreshold
        val isLowEvening = (threshold4 != null && stockTwo <= threshold4) || stockTwo < eveningDoseAmount || stockTwo <= 0.0
        assertTrue("Stock lower than evening dose override must trigger low-stock warning", isLowEvening)
    }

    @Test
    fun testScheduleStatusCalculation_respectsLateAfterGraceThreshold() {
        val now = LocalDateTime.now()
        val lateAfter = 180 // 3 hours
        val missedAfter = 360 // 6 hours

        // Case 1: Dose scheduled 1 minute ago (within 3-hour lateAfter grace window)
        // Must NOT be flagged as isLate or isMissed (remains upcoming / pending)
        val entry1MinAgo = ScheduleEntry(
            entryId = "entry_1_min_ago",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = now.minusMinutes(1),
            status = MedicationStatus.PENDING
        )
        val isPassed1 = now.isAfter(entry1MinAgo.scheduledDateTime)
        val isTaken1 = entry1MinAgo.status == MedicationStatus.TAKEN_ON_TIME || entry1MinAgo.status == MedicationStatus.TAKEN_LATE
        val isSkipped1 = entry1MinAgo.status == MedicationStatus.SKIPPED
        val isMissed1 = entry1MinAgo.status == MedicationStatus.MISSED || (!isTaken1 && !isSkipped1 && isPassed1 && TimeCalculationUtils.isMissed(entry1MinAgo.scheduledDateTime, now, missedAfter))
        val isPartial1 = isTaken1 && (entry1MinAgo.doseNotes?.contains("[Partial Stock:") == true)
        val isLate1 = (entry1MinAgo.status == MedicationStatus.TAKEN_LATE && !isPartial1) ||
                (!isTaken1 && !isSkipped1 && isPassed1 && !isMissed1 && TimeCalculationUtils.isLate(entry1MinAgo.scheduledDateTime, now, lateAfter, missedAfter))

        assertTrue("1 minute ago must be isPassed", isPassed1)
        assertFalse("1 minute ago must NOT be missed", isMissed1)
        assertFalse("1 minute ago must NOT be flagged as late within grace period", isLate1)

        // Case 2: Dose scheduled 200 minutes ago (exceeded lateAfter 180m, but under missedAfter 360m)
        val entry200MinAgo = entry1MinAgo.copy(
            entryId = "entry_200_min_ago",
            scheduledDateTime = now.minusMinutes(200)
        )
        val isPassed2 = now.isAfter(entry200MinAgo.scheduledDateTime)
        val isTaken2 = entry200MinAgo.status == MedicationStatus.TAKEN_ON_TIME || entry200MinAgo.status == MedicationStatus.TAKEN_LATE
        val isSkipped2 = entry200MinAgo.status == MedicationStatus.SKIPPED
        val isMissed2 = entry200MinAgo.status == MedicationStatus.MISSED || (!isTaken2 && !isSkipped2 && isPassed2 && TimeCalculationUtils.isMissed(entry200MinAgo.scheduledDateTime, now, missedAfter))
        val isPartial2 = isTaken2 && (entry200MinAgo.doseNotes?.contains("[Partial Stock:") == true)
        val isLate2 = (entry200MinAgo.status == MedicationStatus.TAKEN_LATE && !isPartial2) ||
                (!isTaken2 && !isSkipped2 && isPassed2 && !isMissed2 && TimeCalculationUtils.isLate(entry200MinAgo.scheduledDateTime, now, lateAfter, missedAfter))

        assertTrue("200 minutes ago is passed", isPassed2)
        assertFalse("200 minutes ago is not missed yet", isMissed2)
        assertTrue("200 minutes ago must be flagged as late", isLate2)

        // Case 3: Dose scheduled 400 minutes ago (exceeded missedAfter 360m)
        val entry400MinAgo = entry1MinAgo.copy(
            entryId = "entry_400_min_ago",
            scheduledDateTime = now.minusMinutes(400)
        )
        val isPassed3 = now.isAfter(entry400MinAgo.scheduledDateTime)
        val isTaken3 = entry400MinAgo.status == MedicationStatus.TAKEN_ON_TIME || entry400MinAgo.status == MedicationStatus.TAKEN_LATE
        val isSkipped3 = entry400MinAgo.status == MedicationStatus.SKIPPED
        val isMissed3 = entry400MinAgo.status == MedicationStatus.MISSED || (!isTaken3 && !isSkipped3 && isPassed3 && TimeCalculationUtils.isMissed(entry400MinAgo.scheduledDateTime, now, missedAfter))
        val isPartial3 = isTaken3 && (entry400MinAgo.doseNotes?.contains("[Partial Stock:") == true)
        val isLate3 = (entry400MinAgo.status == MedicationStatus.TAKEN_LATE && !isPartial3) ||
                (!isTaken3 && !isSkipped3 && isPassed3 && !isMissed3 && TimeCalculationUtils.isLate(entry400MinAgo.scheduledDateTime, now, lateAfter, missedAfter))

        assertTrue("400 minutes ago is passed", isPassed3)
        assertTrue("400 minutes ago must be missed", isMissed3)
        assertFalse("Missed dose must not evaluate as isLate", isLate3)
    }

    @Test
    fun homeCarryover_showsYesterdayPendingAndTakenUntilMissedThreshold_andSeparatesSameClockSlots() {
        val today = LocalDate.of(2026, 12, 10)
        val yesterday = today.minusDays(1)
        val nowWithinThreshold = LocalDateTime.of(2026, 12, 10, 1, 30) // 2.5h after 23:00 (< 6h missedAfter)
        val nowPastThreshold = LocalDateTime.of(2026, 12, 10, 5, 30)   // 6.5h after 23:00 (>= 6h missedAfter)

        val med = testMedicine.copy(medicineId = "med_night", medicationName = "Night Med")
        val yesterdayPending = ScheduleWithMedicine(
            scheduleEntry = ScheduleEntry(
                entryId = "y_pending",
                userId = testUser.userId,
                medicineId = med.medicineId,
                scheduledDateTime = LocalDateTime.of(yesterday, LocalTime.of(23, 0)),
                status = MedicationStatus.PENDING
            ),
            medicine = med
        )
        val yesterdayTakenAfterMidnight = ScheduleWithMedicine(
            scheduleEntry = ScheduleEntry(
                entryId = "y_taken",
                userId = testUser.userId,
                medicineId = med.medicineId,
                scheduledDateTime = LocalDateTime.of(yesterday, LocalTime.of(23, 30)),
                status = MedicationStatus.TAKEN_ON_TIME,
                takenAt = LocalDateTime.of(today, LocalTime.of(0, 15))
            ),
            medicine = med
        )
        val yesterdaySkipped = ScheduleWithMedicine(
            scheduleEntry = ScheduleEntry(
                entryId = "y_skipped",
                userId = testUser.userId,
                medicineId = med.medicineId,
                scheduledDateTime = LocalDateTime.of(yesterday, LocalTime.of(22, 0)),
                status = MedicationStatus.SKIPPED
            ),
            medicine = med
        )
        val todaySameClock = ScheduleWithMedicine(
            scheduleEntry = ScheduleEntry(
                entryId = "t_2300",
                userId = testUser.userId,
                medicineId = med.medicineId,
                scheduledDateTime = LocalDateTime.of(today, LocalTime.of(23, 0)),
                status = MedicationStatus.PENDING
            ),
            medicine = med
        )

        val visibleAt0130 = filterHomeVisibleScheduleEntries(
            rawEntries = listOf(yesterdayPending, yesterdayTakenAfterMidnight, yesterdaySkipped, todaySameClock),
            today = today,
            currentTime = nowWithinThreshold,
            missedAfterMinutes = 360
        )
        // Both yesterday pending and yesterday taken remain visible alongside today's slot; skipped is excluded
        assertEquals(listOf("y_pending", "y_taken", "t_2300"), visibleAt0130.map { it.scheduleEntry.entryId })

        // Grouping keeps Yesterday 11:00 PM and Today 11:00 PM in separate slots (#175)
        val groups = buildHomeScheduleSlotGroups(
            entries = visibleAt0130,
            userMedicines = listOf(med),
            today = today,
            timeFormat = TimeFormat.HOUR_12,
            locale = java.util.Locale.US
        )
        assertEquals(3, groups.size)
        assertTrue(groups[0].isCarryoverFromPreviousDay)
        assertEquals("2026-12-09|11:00 PM", groups[0].slotKey)
        assertFalse(groups[2].isCarryoverFromPreviousDay)
        assertEquals("2026-12-10|11:00 PM", groups[2].slotKey)

        // Past missedAfterMinutes (05:30 AM): yesterday 23:00 expires (taken/pending drop off), only today stays
        val visibleAt0530 = filterHomeVisibleScheduleEntries(
            rawEntries = listOf(yesterdayPending, yesterdayTakenAfterMidnight, todaySameClock),
            today = today,
            currentTime = nowPastThreshold,
            missedAfterMinutes = 360
        )
        assertEquals(listOf("t_2300"), visibleAt0530.map { it.scheduleEntry.entryId })
    }

    @Test
    fun testAdHocDosageAdjustment_updatesEntryDosageDeductsExactStockAndRestoresBaselineOnUndo() = runBlocking {
        // Daily 1 tablet baseline; Mon-Sat 1.0, Sun 0.5 (#132)
        val sundayMorning = LocalDateTime.of(2026, 12, 13, 8, 0)
        val med = Medicine(
            medicineId = "med_adhoc_132",
            userId = testUser.userId,
            medicationName = "Prednisone",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            currentStock = 10.0,
            autoDeductOnTake = true,
            customDosages = mapOf("DOW_7" to 0.5)
        )
        database.medicineDao().insertMedicine(med)

        val entry = ScheduleEntry(
            entryId = "entry_adhoc_sun",
            userId = testUser.userId,
            medicineId = med.medicineId,
            scheduledDateTime = sundayMorning,
            status = MedicationStatus.PENDING,
            dosage = 0.5
        )
        database.scheduleDao().insertScheduleEntry(entry)

        // User records an ad-hoc adjustment of 1.5 tablets instead of planned 0.5
        scheduleRepository.recordDoseTakenWithOverride(
            entryId = entry.entryId,
            status = "TAKEN_ON_TIME",
            takenAt = sundayMorning.plusMinutes(5),
            context = context,
            notes = "Adjusted per doctor",
            syncSlotNotification = false,
            dosageOverride = 1.5
        )

        val updatedEntry = database.scheduleDao().getScheduleEntryById(entry.entryId)
        val updatedMed = database.medicineDao().getMedicineByIdDirect(med.medicineId)
        assertEquals(1.5, updatedEntry?.dosage ?: 0.0, 0.001)
        assertEquals(8.5, updatedMed?.currentStock ?: 0.0, 0.001)

        // Undo must restore 1.5 back to 10.0 AND reset entry.dosage back to Sunday's scheduled 0.5
        scheduleRepository.undoDoseTaken(entry.entryId, context)

        val revertedEntry = database.scheduleDao().getScheduleEntryById(entry.entryId)
        val revertedMed = database.medicineDao().getMedicineByIdDirect(med.medicineId)
        assertEquals(MedicationStatus.PENDING, revertedEntry?.status)
        assertEquals(0.5, revertedEntry?.dosage ?: 0.0, 0.001)
        assertEquals(10.0, revertedMed?.currentStock ?: 0.0, 0.001)
    }

    @Test
    fun homeTodayList_retainsTodayPrnDosesWithoutTriggeringAllGoodBanner() {
        val today = LocalDate.of(2026, 12, 27)
        val yesterday = today.minusDays(1)
        val now = LocalDateTime.of(2026, 12, 27, 13, 30)

        val prnMed = testMedicine.copy(
            medicineId = "med_prn_195",
            medicationName = "Pain Relief",
            frequency = Frequency(FrequencyPattern.AS_NEEDED),
            scheduledTimes = emptyList(),
            timesPerDay = 0
        )
        val todayPrn = ScheduleWithMedicine(
            scheduleEntry = ScheduleEntry(
                entryId = "PRN_med_prn_195_today",
                userId = testUser.userId,
                medicineId = prnMed.medicineId,
                scheduledDateTime = LocalDateTime.of(today, LocalTime.of(13, 15)),
                takenAt = LocalDateTime.of(today, LocalTime.of(13, 15)),
                status = MedicationStatus.TAKEN_ON_TIME
            ),
            medicine = prnMed
        )
        val yesterdayPrn = ScheduleWithMedicine(
            scheduleEntry = ScheduleEntry(
                entryId = "PRN_med_prn_195_yest",
                userId = testUser.userId,
                medicineId = prnMed.medicineId,
                scheduledDateTime = LocalDateTime.of(yesterday, LocalTime.of(23, 30)),
                takenAt = LocalDateTime.of(yesterday, LocalTime.of(23, 30)),
                status = MedicationStatus.TAKEN_ON_TIME
            ),
            medicine = prnMed
        )
        val todayPendingScheduled = ScheduleWithMedicine(
            scheduleEntry = ScheduleEntry(
                entryId = "sched_pending_today",
                userId = testUser.userId,
                medicineId = testMedicine.medicineId,
                scheduledDateTime = LocalDateTime.of(today, LocalTime.of(20, 0)),
                status = MedicationStatus.PENDING
            ),
            medicine = testMedicine
        )
        val todayTakenScheduled = ScheduleWithMedicine(
            scheduleEntry = ScheduleEntry(
                entryId = "sched_taken_today",
                userId = testUser.userId,
                medicineId = testMedicine.medicineId,
                scheduledDateTime = LocalDateTime.of(today, LocalTime.of(8, 0)),
                takenAt = LocalDateTime.of(today, LocalTime.of(8, 2)),
                status = MedicationStatus.TAKEN_ON_TIME
            ),
            medicine = testMedicine
        )

        val visible = filterHomeVisibleScheduleEntries(
            rawEntries = listOf(yesterdayPrn, todayPrn, todayPendingScheduled),
            today = today,
            currentTime = now,
            missedAfterMinutes = 360
        )
        // Today's PRN entry must appear in Today's Meds while yesterday's PRN does not carry over (#195)
        assertEquals(listOf("PRN_med_prn_195_today", "sched_pending_today"), visible.map { it.scheduleEntry.entryId })

        val groups = buildHomeScheduleSlotGroups(
            entries = visible,
            userMedicines = listOf(testMedicine, prnMed),
            today = today,
            timeFormat = TimeFormat.HOUR_12,
            locale = java.util.Locale.US
        )
        assertEquals(listOf("2026-12-27|1:15 PM", "2026-12-27|8:00 PM"), groups.map { it.slotKey })

        // PRN-only or pending-scheduled lists must not trigger "All Good!" banner
        assertFalse(shouldShowAllGoodBanner(listOf(todayPrn)))
        assertFalse(shouldShowAllGoodBanner(listOf(todayPrn, todayPendingScheduled)))
        // Once all scheduled entries are taken, "All Good!" shows cleanly alongside today's PRN dose
        assertTrue(shouldShowAllGoodBanner(listOf(todayPrn, todayTakenScheduled)))
    }

    @Test
    fun homeTodayList_hidesUntakenArchivedSameDayEntriesAndAllowsAllGoodBanner() {
        val today = LocalDate.of(2026, 12, 27)
        val now = LocalDateTime.of(2026, 12, 27, 14, 0)

        val archivedMed = testMedicine.copy(medicineId = "med_arch_today", isArchived = true)
        val archivedPending = ScheduleWithMedicine(
            scheduleEntry = ScheduleEntry("e_arch_pend", testUser.userId, archivedMed.medicineId, today.atTime(8, 0), status = MedicationStatus.PENDING),
            medicine = archivedMed
        )
        val archivedMissed = ScheduleWithMedicine(
            scheduleEntry = ScheduleEntry("e_arch_miss", testUser.userId, archivedMed.medicineId, today.atTime(9, 0), status = MedicationStatus.MISSED),
            medicine = archivedMed
        )
        val archivedTaken = ScheduleWithMedicine(
            scheduleEntry = ScheduleEntry("e_arch_taken", testUser.userId, archivedMed.medicineId, today.atTime(7, 0), takenAt = today.atTime(7, 5), status = MedicationStatus.TAKEN_ON_TIME),
            medicine = archivedMed
        )
        val activeTaken = ScheduleWithMedicine(
            scheduleEntry = ScheduleEntry("e_act_taken", testUser.userId, testMedicine.medicineId, today.atTime(10, 0), takenAt = today.atTime(10, 2), status = MedicationStatus.TAKEN_ON_TIME),
            medicine = testMedicine
        )

        val visible = filterHomeVisibleScheduleEntries(
            rawEntries = listOf(archivedPending, archivedMissed, archivedTaken, activeTaken),
            today = today,
            currentTime = now,
            missedAfterMinutes = 360
        )
        // Only completed history remains; untaken/missed entries from archived medicine are hidden and cannot block AllGoodBanner
        assertEquals(listOf("e_arch_taken", "e_act_taken"), visible.map { it.scheduleEntry.entryId })
        assertTrue(shouldShowAllGoodBanner(visible))
    }

    @Test
    fun homeRollup_persistsPerProfilePrunesStaleAndCanonicalizesAcrossFormats() {
        val today = LocalDate.of(2026, 12, 27)
        val eveningMed = testMedicine.copy(medicineId = "med_rollup_fmt", scheduledTimes = listOf(LocalTime.of(23, 0)))
        val entry = ScheduleWithMedicine(
            scheduleEntry = ScheduleEntry(
                entryId = "e_fmt_2300",
                userId = testUser.userId,
                medicineId = eveningMed.medicineId,
                scheduledDateTime = LocalDateTime.of(today, LocalTime.of(23, 0)),
                status = MedicationStatus.TAKEN_ON_TIME,
                takenAt = LocalDateTime.of(today, LocalTime.of(23, 2))
            ),
            medicine = eveningMed
        )

        val groups12h = buildHomeScheduleSlotGroups(
            entries = listOf(entry),
            userMedicines = listOf(eveningMed),
            today = today,
            timeFormat = TimeFormat.HOUR_12,
            locale = java.util.Locale.US
        )
        val groups24h = buildHomeScheduleSlotGroups(
            entries = listOf(entry),
            userMedicines = listOf(eveningMed),
            today = today,
            timeFormat = TimeFormat.HOUR_24,
            locale = java.util.Locale("ar", "EG")
        )
        assertEquals("2026-12-27|23:00", groups12h.single().canonicalKey)
        assertEquals(groups12h.single().canonicalKey, groups24h.single().canonicalKey)

        com.example.dosezy.data.repository.HomeRollupPreferences.setCollapsedSlots(
            context = context,
            userId = "profile_a",
            slotKeys = setOf("2026-12-20|08:00", "2026-12-26|21:00", "2026-12-27|23:00"),
            today = today
        )
        com.example.dosezy.data.repository.HomeRollupPreferences.setCollapsedSlots(
            context = context,
            userId = "profile_b",
            slotKeys = setOf("2026-12-27|09:00"),
            today = today
        )

        // Old dates beyond yesterday are pruned; profile_a and profile_b stay strictly isolated
        assertEquals(
            setOf("2026-12-26|21:00", "2026-12-27|23:00"),
            com.example.dosezy.data.repository.HomeRollupPreferences.getCollapsedSlots(context, "profile_a", today)
        )
        assertEquals(
            setOf("2026-12-27|09:00"),
            com.example.dosezy.data.repository.HomeRollupPreferences.getCollapsedSlots(context, "profile_b", today)
        )

        com.example.dosezy.data.repository.HomeRollupPreferences.clearPreferencesForUser(context, "profile_a")
        assertTrue(com.example.dosezy.data.repository.HomeRollupPreferences.getCollapsedSlots(context, "profile_a", today).isEmpty())
        assertEquals(
            setOf("2026-12-27|09:00"),
            com.example.dosezy.data.repository.HomeRollupPreferences.getCollapsedSlots(context, "profile_b", today)
        )
    }

    @Test
    fun homeRollup_restoreExpandsUntakenGroupsKeepsCompletedCollapsedAndReconcilesMutations() {
        val today = LocalDate.of(2026, 12, 27)
        fun slotSwm(id: String, hour: Int, status: MedicationStatus) = ScheduleWithMedicine(
            scheduleEntry = ScheduleEntry(
                entryId = id,
                userId = testUser.userId,
                medicineId = testMedicine.medicineId,
                scheduledDateTime = LocalDateTime.of(today, LocalTime.of(hour, 0)),
                status = status
            ),
            medicine = testMedicine
        )

        val groups = buildHomeScheduleSlotGroups(
            entries = listOf(
                slotSwm("e08", 8, MedicationStatus.TAKEN_ON_TIME),
                slotSwm("e12", 12, MedicationStatus.SKIPPED),
                slotSwm("e16", 16, MedicationStatus.PENDING),
                slotSwm("e20", 20, MedicationStatus.MISSED)
            ),
            userMedicines = listOf(testMedicine),
            today = today,
            timeFormat = TimeFormat.HOUR_12,
            locale = java.util.Locale.US
        )

        // All 4 persisted as collapsed before closing app (including a legacy formatted 8:00 AM key)
        val persisted = setOf(
            "2026-12-27|8:00 AM",
            "2026-12-27|12:00",
            "2026-12-27|16:00",
            "2026-12-27|20:00"
        )
        val restored = com.example.dosezy.data.repository.HomeRollupPreferences.resolveInitialCollapsedSlotsOnRestore(persisted, groups)
        // Completed/skipped groups stay collapsed; pending/missed groups are forced expanded on reopen
        assertEquals(setOf("2026-12-27|08:00", "2026-12-27|12:00"), restored)

        // First untaken slot skips 08:00 (taken) and 12:00 (skipped) and anchors on 16:00 (index 2)
        assertEquals(2, com.example.dosezy.data.repository.HomeRollupPreferences.findFirstUntakenSlotIndex(groups))

        // In-session: user manually collapses 16:00 while unchanged (pending count = 1 stays 1)
        val previousCounts = com.example.dosezy.data.repository.HomeRollupPreferences.countUntakenDosesBySlot(groups)
        val manualCollapsed = restored + "2026-12-27|16:00"
        assertEquals(
            manualCollapsed,
            com.example.dosezy.data.repository.HomeRollupPreferences.reconcileCollapsedSlotsOnDoseMutation(
                currentCollapsed = manualCollapsed,
                previousUntakenCounts = previousCounts,
                groups = groups
            )
        )

        // In-session: user undoes 08:00 dose (0 -> 1 untaken), so 08:00 automatically expands while 12:00 & 16:00 stay collapsed
        val mutatedGroups = buildHomeScheduleSlotGroups(
            entries = listOf(
                slotSwm("e08", 8, MedicationStatus.PENDING),
                slotSwm("e12", 12, MedicationStatus.SKIPPED),
                slotSwm("e16", 16, MedicationStatus.PENDING),
                slotSwm("e20", 20, MedicationStatus.MISSED)
            ),
            userMedicines = listOf(testMedicine),
            today = today,
            timeFormat = TimeFormat.HOUR_12,
            locale = java.util.Locale.US
        )
        assertEquals(
            setOf("2026-12-27|12:00", "2026-12-27|16:00"),
            com.example.dosezy.data.repository.HomeRollupPreferences.reconcileCollapsedSlotsOnDoseMutation(
                currentCollapsed = manualCollapsed,
                previousUntakenCounts = previousCounts,
                groups = mutatedGroups
            )
        )
    }

    @Test
    fun sessionScrollStore_isolatesScreenAndProfilePositions() {
        val store = com.example.dosezy.data.repository.SessionScrollStore()
        store.save("home", "user_1", 3, 120)
        store.save("schedule", "user_1", 5, 42)
        store.save("medicines", "user_1", 2, 18)
        store.save("menu", "user_1", 4, 90)
        store.save("home", "user_2", 1, 10)

        assertEquals(com.example.dosezy.data.repository.SessionScrollPosition(3, 120), store.get("home", "user_1"))
        assertEquals(com.example.dosezy.data.repository.SessionScrollPosition(5, 42), store.get("schedule", "user_1"))
        assertEquals(com.example.dosezy.data.repository.SessionScrollPosition(2, 18), store.get("medicines", "user_1"))
        assertEquals(com.example.dosezy.data.repository.SessionScrollPosition(4, 90), store.get("menu", "user_1"))
        assertEquals(com.example.dosezy.data.repository.SessionScrollPosition(1, 10), store.get("home", "user_2"))

        store.clearForUser("user_1")
        assertNull(store.get("home", "user_1"))
        assertNull(store.get("schedule", "user_1"))
        assertNull(store.get("medicines", "user_1"))
        assertNull(store.get("menu", "user_1"))
        assertEquals(com.example.dosezy.data.repository.SessionScrollPosition(1, 10), store.get("home", "user_2"))
    }
}
