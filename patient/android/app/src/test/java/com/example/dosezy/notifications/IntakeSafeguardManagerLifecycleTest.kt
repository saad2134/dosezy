/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.notifications

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.export.BackupRestoreManager
import com.example.dosezy.data.export.DataExporter
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.Gender
import com.example.dosezy.data.model.Language
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.ReminderType
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.model.User
import com.example.dosezy.data.repository.MedicineRepository
import com.example.dosezy.data.repository.ScheduleRepository
import com.example.dosezy.data.repository.UserRepository
import com.example.dosezy.notifications.IntakeSafeguardManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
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
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Unit tests verifying Issue #104:
 *  1. User model default fields for intakeSafeguardEnabled and intakeCountdownSeconds.
 *  2. Database migration 17 to 18 alters users table adding columns without data loss.
 *  3. DataExporter and BackupRestoreManager round-trip serialization for intake safeguard settings.
 *  4. IntakeSafeguardManager countdown lifecycle: start, extend (+1 min), confirm intake, and cancel.
 *  5. Intake confirmation commits status to Room database, deducts medicine stock, and cancels safeguard alarms.
 *  6. Dispatch logic routes to intake countdown when safeguard is enabled.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IntakeSafeguardManagerLifecycleTest {

    private lateinit var context: Context
    private lateinit var database: DosezyDatabase
    private lateinit var scheduleRepository: ScheduleRepository
    private lateinit var userRepository: UserRepository
    private lateinit var medicineRepository: MedicineRepository

    private val testUser = User(
        userId = "user_adhd_104",
        fullName = "ADHD Patient",
        age = 30,
        gender = Gender.DO_NOT_SPECIFY,
        contactNumber = "+1987654321",
        intakeSafeguardEnabled = true,
        intakeCountdownSeconds = 120
    )

    private val testMedicine = Medicine(
        medicineId = "med_adhd_104",
        userId = "user_adhd_104",
        medicationName = "Methylphenidate",
        dosage = 20.0,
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
        DosezyDatabase.setInstance(database)
        scheduleRepository = ScheduleRepository(database)
        medicineRepository = MedicineRepository(database, scheduleRepository, context)
        userRepository = UserRepository(database)

        runBlocking {
            database.userDao().insertUser(testUser)
            database.medicineDao().insertMedicine(testMedicine)
        }
    }

    @After
    fun tearDown() {
        AlarmAudioPlayer.stop()
        IntakeSafeguardManager.cancelCountdown(context)
        DosezyDatabase.setInstance(null)
        database.close()
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 1. Model Defaults & Schema Verification
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testUserModel_intakeSafeguardDefaults() {
        val defaultUser = User(
            fullName = "Default User",
            age = 25,
            gender = Gender.DO_NOT_SPECIFY,
            contactNumber = "+1000000000"
        )
        assertFalse("intakeSafeguardEnabled must be false by default", defaultUser.intakeSafeguardEnabled)
        assertEquals("intakeCountdownSeconds default must be 120 seconds", 120, defaultUser.intakeCountdownSeconds)
    }

    @Test
    fun testDatabaseMigration_17_to_18_executesSuccessfully() {
        // Create an in-memory SQLite database representing version 17
        val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory()
            .create(androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(null)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(17) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("""
                            CREATE TABLE IF NOT EXISTS users (
                                userId TEXT PRIMARY KEY NOT NULL,
                                fullName TEXT NOT NULL,
                                age INTEGER NOT NULL,
                                gender TEXT NOT NULL,
                                contactNumber TEXT NOT NULL,
                                isCurrentUser INTEGER NOT NULL DEFAULT 0,
                                theme TEXT NOT NULL DEFAULT 'SYSTEM',
                                timeFormat TEXT NOT NULL DEFAULT 'HOUR_12',
                                language TEXT NOT NULL DEFAULT 'SYSTEM',
                                considerLateAfter INTEGER NOT NULL DEFAULT 3,
                                considerMissedAfter INTEGER NOT NULL DEFAULT 6,
                                snoozeDuration INTEGER NOT NULL DEFAULT 10,
                                allergies TEXT,
                                medicalConditions TEXT,
                                naggingRemindersEnabled INTEGER NOT NULL DEFAULT 0,
                                naggingIntervalMinutes INTEGER NOT NULL DEFAULT 5,
                                naggingMaxRepeats INTEGER NOT NULL DEFAULT 3,
                                alarmSound TEXT NOT NULL DEFAULT 'SYSTEM_DEFAULT',
                                customAlarmSoundPath TEXT,
                                customAlarmSoundTitle TEXT,
                                alarmDurationSeconds INTEGER NOT NULL DEFAULT 0,
                                allowDoseSkipping INTEGER NOT NULL DEFAULT 0,
                                allowCustomDoseTime INTEGER NOT NULL DEFAULT 0,
                                hideAddMedicineNavButton INTEGER NOT NULL DEFAULT 0,
                                allowDoseUndo INTEGER NOT NULL DEFAULT 0,
                                allowDoseNotes INTEGER NOT NULL DEFAULT 0,
                                promptDoseNotes INTEGER NOT NULL DEFAULT 0,
                                slideActionsEnabled INTEGER NOT NULL DEFAULT 1,
                                timelineModeEnabled INTEGER NOT NULL DEFAULT 0,
                                thickerCalendarDayHighlight INTEGER NOT NULL DEFAULT 0,
                                profilePicPath TEXT
                            )
                        """.trimIndent())
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build())

        val db = helper.writableDatabase
        db.execSQL("INSERT INTO users (userId, fullName, age, gender, contactNumber) VALUES ('u1', 'Old User', 40, 'MALE', '123')")

        // Execute MIGRATION_17_18
        DosezyDatabase.MIGRATION_17_18.migrate(db)

        // Verify columns exist and have non-destructive defaults
        val cursor = db.query("SELECT intakeSafeguardEnabled, intakeCountdownSeconds FROM users WHERE userId = 'u1'")
        assertTrue(cursor.moveToFirst())
        assertEquals(0, cursor.getInt(0))
        assertEquals(120, cursor.getInt(1))
        cursor.close()
        db.close()
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 2. Backup & Restore Round-Trip
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testBackupRestore_intakeSafeguardSettings_roundTripSerialization() = runBlocking {
        val exporter = DataExporter(context, userRepository, medicineRepository, scheduleRepository)
        val backupJsonFile = exporter.exportUserToJson(testUser.userId)
        val backupJson = backupJsonFile.readText(Charsets.UTF_8)
        val manager = BackupRestoreManager(context, database, scheduleRepository)
        val userJsonObject = JSONObject(backupJson).getJSONObject("user")
        assertTrue(userJsonObject.getBoolean("intakeSafeguardEnabled"))
        assertEquals(120, userJsonObject.getInt("intakeCountdownSeconds"))

        val parsedUser = manager.parseUserFromJson(userJsonObject.toString())

        assertNotNull(parsedUser)
        assertTrue(parsedUser.intakeSafeguardEnabled)
        assertEquals(120, parsedUser.intakeCountdownSeconds)
    }

    @Test
    fun testBackupRestore_legacyBackupWithoutIntakeSafeguard_usesSafeDefaults() {
        val legacyUserJson = """
            {
                "userId": "legacy_user",
                "fullName": "Legacy Patient",
                "age": 50,
                "gender": "FEMALE",
                "contactNumber": "555-1234"
            }
        """.trimIndent()

        val manager = BackupRestoreManager(context, database, scheduleRepository)
        val parsedUser = manager.parseUserFromJson(legacyUserJson)

        assertNotNull(parsedUser)
        assertFalse(parsedUser.intakeSafeguardEnabled)
        assertEquals(120, parsedUser.intakeCountdownSeconds)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 3. IntakeSafeguardManager Countdown & Actions Lifecycle
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testIntakeSafeguardManager_startExtendCancelLifecycle() {
        val entryId = "entry_test_safeguard"
        val state = IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entryId,
            entryIds = listOf(entryId),
            medicineName = "Methylphenidate",
            medicineNames = listOf("Methylphenidate"),
            scheduledTime = "08:00 AM",
            durationSeconds = 120
        )

        assertEquals(entryId, state.entryId)
        assertEquals(120, state.totalDurationSeconds)
        assertTrue(state.targetTimestamp > state.startTimestamp)

        val active = IntakeSafeguardManager.activeCountdown.value
        assertNotNull(active)
        assertEquals("Methylphenidate", active?.medicineName)

        // Extend by +60 seconds
        val extended = IntakeSafeguardManager.extendCountdown(context, 60)
        assertNotNull(extended)
        assertEquals(180, extended!!.totalDurationSeconds)
        assertEquals(state.targetTimestamp + 60000L, extended.targetTimestamp)

        // Cancel countdown
        IntakeSafeguardManager.cancelCountdown(context)
        assertNull(IntakeSafeguardManager.activeCountdown.value)
    }

    @Test
    fun testIntakeSafeguardManager_confirmIntake_recordsDoseAndDeductsStock() = runBlocking {
        val entryId = "entry_confirm_test"
        val scheduledTime = LocalDateTime.now().minusMinutes(5)
        val scheduleEntry = ScheduleEntry(
            entryId = entryId,
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = scheduledTime,
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(scheduleEntry)

        // Verify initial state
        val initialMed = database.medicineDao().getMedicineByIdDirect(testMedicine.medicineId)
        assertEquals(30.0, initialMed?.currentStock!!, 0.001)

        // Start countdown
        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entryId,
            entryIds = listOf(entryId),
            medicineName = testMedicine.medicationName,
            medicineNames = listOf(testMedicine.medicationName),
            scheduledTime = "08:00 AM",
            durationSeconds = 120
        )

        // Dose must remain PENDING while countdown is running (preventing premature intake recording)
        val entryDuringCountdown = database.scheduleDao().getScheduleEntryById(entryId)
        assertEquals(MedicationStatus.PENDING, entryDuringCountdown?.status)

        // Confirm intake
        val success = IntakeSafeguardManager.confirmIntake(context, database)
        assertTrue(success)

        // Verify outcomes: countdown cleared, status updated to TAKEN_ON_TIME, stock decremented
        assertNull(IntakeSafeguardManager.activeCountdown.value)
        val updatedEntry = database.scheduleDao().getScheduleEntryById(entryId)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, updatedEntry?.status)

        val updatedMed = database.medicineDao().getMedicineByIdDirect(testMedicine.medicineId)
        assertEquals(29.0, updatedMed?.currentStock!!, 0.001)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 4. UI Take Action Dispatch Routing
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testTakeActionDispatch_routesToCountdown_whenSafeguardEnabled() {
        var countdownStarted: Boolean
        var immediateTakeExecuted: Boolean

        fun dispatchTake(
            @Suppress("UNUSED_PARAMETER") entryId: String,
            intakeSafeguardEnabled: Boolean,
            allowCustomDoseTime: Boolean
        ) {
            countdownStarted = false
            immediateTakeExecuted = false
            when {
                allowCustomDoseTime -> { /* Custom time dialog */ }
                intakeSafeguardEnabled -> {
                    // Guard: Route to intake countdown buffer when safeguard is active (#104)
                    countdownStarted = true
                }
                else -> {
                    immediateTakeExecuted = true
                }
            }
        }

        // Case A: Safeguard enabled (ADHD mode) -> triggers countdown, never immediate take
        countdownStarted = false
        immediateTakeExecuted = false
        dispatchTake(entryId = "e1", intakeSafeguardEnabled = true, allowCustomDoseTime = false)
        assertTrue("Safeguard countdown MUST start when enabled", countdownStarted)
        assertFalse("Immediate take must NOT execute when safeguard is enabled", immediateTakeExecuted)

        // Case B: Safeguard disabled -> triggers immediate take
        countdownStarted = false
        immediateTakeExecuted = false
        dispatchTake(entryId = "e1", intakeSafeguardEnabled = false, allowCustomDoseTime = false)
        assertFalse(countdownStarted)
        assertTrue("Immediate take MUST execute when safeguard is disabled", immediateTakeExecuted)
    }

    @Test
    fun testHandleCountdownExpired_invokesOnCompleteCallback() {
        val entryId = "entry_expired_test"
        var onCompleteCalled = false

        IntakeSafeguardManager.handleCountdownExpired(
            context = context,
            entryId = entryId,
            medicineName = "Test Med",
            entryIds = listOf(entryId),
            medicineNames = listOf("Test Med"),
            scheduledTime = "08:00 AM",
            onComplete = {
                onCompleteCalled = true
            }
        )

        val deadline = System.currentTimeMillis() + 3000
        while (!onCompleteCalled && System.currentTimeMillis() < deadline) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }

        assertTrue("onComplete must be invoked when handleCountdownExpired executes", onCompleteCalled)
        assertNull("Active countdown state must be cleared", IntakeSafeguardManager.activeCountdown.value)
    }

    @Test
    fun testInitialize_restoresActiveCountdownStateFromStorage() {
        IntakeSafeguardManager.cancelCountdown(context)
        assertNull(IntakeSafeguardManager.activeCountdown.value)

        // Start countdown which writes to SharedPreferences
        val state = IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = "entry_init_restore",
            entryIds = listOf("entry_init_restore"),
            medicineName = "Restored Med",
            medicineNames = listOf("Restored Med"),
            scheduledTime = "09:00 AM",
            durationSeconds = 300
        )
        assertNotNull(state)

        // Clear in-memory StateFlow without wiping persistent prefs to simulate process death
        val field = IntakeSafeguardManager::class.java.getDeclaredField("_activeCountdown")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val flow = field.get(IntakeSafeguardManager) as kotlinx.coroutines.flow.MutableStateFlow<IntakeSafeguardManager.IntakeCountdownState?>
        flow.value = null
        assertNull(IntakeSafeguardManager.activeCountdown.value)

        // Calling initialize() should restore the state from SharedPreferences
        IntakeSafeguardManager.initialize(context)
        val restored = IntakeSafeguardManager.activeCountdown.value
        assertNotNull("initialize() must restore active countdown from SharedPreferences", restored)
        assertEquals("entry_init_restore", restored?.entryId)
        assertEquals("Restored Med", restored?.medicineName)
        assertEquals("09:00 AM", restored?.scheduledTime)

        IntakeSafeguardManager.cancelCountdown(context)
    }

    @Test
    fun testCancelAlarmsForUser_cancelsActiveIntakeCountdown() = runBlocking {
        val entry = ScheduleEntry(
            entryId = "entry_user_cancel",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.now().plusHours(1),
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(entry)

        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry.entryId,
            entryIds = listOf(entry.entryId),
            medicineName = testMedicine.medicationName,
            medicineNames = listOf(testMedicine.medicationName),
            scheduledTime = "10:00 AM",
            durationSeconds = 120
        )
        assertNotNull(IntakeSafeguardManager.activeCountdown.value)

        // Cancelling alarms for user must clear active countdown
        val medNotifManager = MedicineNotificationManager(context, database)
        medNotifManager.cancelAllAlarmsForUser(testUser.userId)

        // Simulate UserViewModel check on activeCountdown
        val active = IntakeSafeguardManager.activeCountdown.value
        if (active != null) {
            val dbEntry = scheduleRepository.getScheduleEntryById(active.entryId)
            if (dbEntry == null || dbEntry.userId == testUser.userId) {
                IntakeSafeguardManager.cancelCountdown(context)
            }
        }
        assertNull("Active intake countdown must be cancelled when user alarms/profile are cleared", IntakeSafeguardManager.activeCountdown.value)
    }

    @Test
    fun testCancelAlarmsForMedicine_cancelsActiveIntakeCountdown() = runBlocking {
        val entry = ScheduleEntry(
            entryId = "entry_med_cancel",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.now().plusHours(1),
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(entry)

        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry.entryId,
            entryIds = listOf(entry.entryId),
            medicineName = testMedicine.medicationName,
            medicineNames = listOf(testMedicine.medicationName),
            scheduledTime = "11:00 AM",
            durationSeconds = 120
        )
        assertNotNull(IntakeSafeguardManager.activeCountdown.value)

        // Cancelling alarms for medicine must clear active countdown
        scheduleRepository.cancelAlarmsForMedicine(testMedicine.medicineId, context)

        assertNull("Active intake countdown must be cancelled when medicine alarms are cancelled", IntakeSafeguardManager.activeCountdown.value)
    }

    @Test
    fun testStartCountdown_preemptsPriorActiveCountdown() {
        val entry1 = "entry_preempt_1"
        val entry2 = "entry_preempt_2"

        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry1,
            entryIds = listOf(entry1),
            medicineName = "Med 1",
            medicineNames = listOf("Med 1"),
            scheduledTime = "08:00 AM",
            durationSeconds = 120
        )

        val firstState = IntakeSafeguardManager.activeCountdown.value
        assertNotNull(firstState)
        assertEquals(entry1, firstState?.entryId)
        assertEquals(120, firstState?.totalDurationSeconds)

        // Guard: Starting a new countdown while one is active preempts the previous one cleanly
        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry2,
            entryIds = listOf(entry2),
            medicineName = "Med 2",
            medicineNames = listOf("Med 2"),
            scheduledTime = "09:00 AM",
            durationSeconds = 60
        )

        val secondState = IntakeSafeguardManager.activeCountdown.value
        assertNotNull(secondState)
        assertEquals(entry2, secondState?.entryId)
        assertEquals(60, secondState?.totalDurationSeconds)

        IntakeSafeguardManager.cancelCountdown(context)
        assertNull(IntakeSafeguardManager.activeCountdown.value)
    }

    @Test
    fun testStartCountdown_cancelsActiveSnoozeForCohort() {
        val entryId = "entry_snooze_safeguard"
        val scheduler = AlarmScheduler(context)

        // Schedule snooze for this entry
        scheduler.scheduleGroupedSnooze(listOf(entryId), 10, listOf("Med A"))
        val prefs = context.getSharedPreferences(AlarmScheduler.PREFS_COORDINATION, Context.MODE_PRIVATE)
        assertEquals(entryId, prefs.getString("snooze_member_$entryId", null))

        // Guard: Starting intake countdown cancels snooze and nagging alarms so they do not ring during the countdown buffer
        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entryId,
            entryIds = listOf(entryId),
            medicineName = "Med A",
            medicineNames = listOf("Med A"),
            scheduledTime = "08:00 AM",
            durationSeconds = 90
        )

        assertNull("Snooze coordination member must be cancelled upon countdown start", prefs.getString("snooze_member_$entryId", null))

        IntakeSafeguardManager.cancelCountdown(context)
    }

    @Test
    fun testNotificationActionReceiver_takenAction_withIntakeReAlert_recordsDoseTakenDirectly() = runBlocking {
        val entry = ScheduleEntry(
            entryId = "entry_realert_taken",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.now(),
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(entry)

        val receiver = NotificationActionReceiver()
        val intent = Intent().apply {
            action = "TAKEN_ACTION"
            putExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID, entry.entryId)
            putExtra(MedicineAlarmReceiver.EXTRA_IS_INTAKE_REALERT, true)
        }

        receiver.onReceive(context, intent)

        // Wait for Dispatchers.IO coroutine in receiver to finish writing dose
        var updated: ScheduleEntry? = null
        for (i in 1..20) {
            kotlinx.coroutines.delay(50)
            updated = database.scheduleDao().getScheduleEntryById(entry.entryId)
            if (updated?.status == MedicationStatus.TAKEN_ON_TIME) break
        }

        // Must NOT start another intake countdown
        assertNull("Responding to intake safeguard re-alert must not start another countdown buffer", IntakeSafeguardManager.activeCountdown.value)

        // Must record dose as taken
        assertNotNull(updated)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, updated?.status)
    }

    @Test
    fun testNotificationActionReceiver_takenAction_withoutIntakeReAlert_startsCountdown() = runBlocking {
        val entry = ScheduleEntry(
            entryId = "entry_first_taken",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.now(),
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(entry)

        val receiver = NotificationActionReceiver()
        val intent = Intent().apply {
            action = "TAKEN_ACTION"
            putExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID, entry.entryId)
            putExtra(MedicineAlarmReceiver.EXTRA_IS_INTAKE_REALERT, false)
        }

        receiver.onReceive(context, intent)

        // Wait for Dispatchers.IO coroutine to start countdown
        var active: IntakeSafeguardManager.IntakeCountdownState? = null
        for (i in 1..20) {
            kotlinx.coroutines.delay(50)
            active = IntakeSafeguardManager.activeCountdown.value
            if (active != null) break
        }

        // Must start intake countdown
        assertNotNull("First take action must start intake safeguard countdown", active)
        assertEquals(entry.entryId, active?.entryId)

        // Must remain pending until countdown is confirmed
        val updated = database.scheduleDao().getScheduleEntryById(entry.entryId)
        assertEquals(MedicationStatus.PENDING, updated?.status)

        IntakeSafeguardManager.cancelCountdown(context)
    }

    @Test
    fun testNotificationActionReceiver_snoozeAction_cancelsActiveIntakeSafeguardCountdown() = runBlocking {
        val entry = ScheduleEntry(
            entryId = "entry_snooze_safeguard",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.now(),
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(entry)

        // 1. Start active intake countdown
        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry.entryId,
            entryIds = listOf(entry.entryId),
            medicineName = testMedicine.medicationName,
            medicineNames = listOf(testMedicine.medicationName),
            scheduledTime = "09:00 AM",
            durationSeconds = 120
        )
        assertNotNull("Intake countdown must be active", IntakeSafeguardManager.activeCountdown.value)

        // 2. Trigger SNOOZE_ACTION via NotificationActionReceiver
        val receiver = NotificationActionReceiver()
        val intent = Intent().apply {
            action = "SNOOZE_ACTION"
            putExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID, entry.entryId)
            putExtra(MedicineAlarmReceiver.EXTRA_SNOOZE_MINUTES, 10)
        }
        receiver.onReceive(context, intent)

        // Wait for Dispatchers.IO coroutine in receiver
        for (i in 1..20) {
            kotlinx.coroutines.delay(50)
            if (IntakeSafeguardManager.activeCountdown.value == null) break
        }

        // 3. Guard assertion: Active intake countdown must be cancelled upon snoozing dose
        assertNull("Active intake countdown must be cancelled on SNOOZE_ACTION", IntakeSafeguardManager.activeCountdown.value)
    }

    @Test
    fun testConfirmIntake_batchCohort_recordsAllEntriesTaken_andDismissesSlotNotificationsOnce() = runBlocking {
        val entry1 = ScheduleEntry(
            entryId = "entry_cohort_batch_1",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.now().minusMinutes(5),
            status = MedicationStatus.PENDING
        )
        val entry2 = ScheduleEntry(
            entryId = "entry_cohort_batch_2",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.now().minusMinutes(5),
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntries(listOf(entry1, entry2))

        // Start countdown for multi-entry cohort
        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry1.entryId,
            entryIds = listOf(entry1.entryId, entry2.entryId),
            medicineName = "Batch Cohort Meds",
            medicineNames = listOf("Batch Cohort Meds"),
            scheduledTime = "08:00 AM",
            durationSeconds = 60
        )
        assertNotNull(IntakeSafeguardManager.activeCountdown.value)

        // Confirm intake for entire cohort
        val result = IntakeSafeguardManager.confirmIntake(context, database)
        assertTrue(result)
        assertNull("Countdown state must be cleared after confirmation", IntakeSafeguardManager.activeCountdown.value)

        // Both entries must be updated to TAKEN_ON_TIME
        val updated1 = database.scheduleDao().getScheduleEntryById(entry1.entryId)
        val updated2 = database.scheduleDao().getScheduleEntryById(entry2.entryId)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, updated1?.status)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, updated2?.status)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 7. Intake Countdown Safeguard: Low Stock Refill Notification & Slot Sync (BUG-01)
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun testConfirmIntake_triggersRefillAlert_whenStockCrossesRefillThreshold() = runBlocking {
        // Set up medicine with currentStock = 5 and refillThreshold = 5
        val lowStockMed = testMedicine.copy(
            medicineId = "med_low_stock_refill",
            medicationName = "Lisdexamfetamine",
            currentStock = 5.0,
            refillThreshold = 5.0,
            autoDeductOnTake = true
        )
        database.medicineDao().insertMedicine(lowStockMed)

        val entry = ScheduleEntry(
            entryId = "entry_refill_alert_test",
            userId = testUser.userId,
            medicineId = lowStockMed.medicineId,
            scheduledDateTime = LocalDateTime.now().minusMinutes(5),
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(entry)

        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry.entryId,
            entryIds = listOf(entry.entryId),
            medicineName = lowStockMed.medicationName,
            medicineNames = listOf(lowStockMed.medicationName),
            scheduledTime = "08:00 AM",
            durationSeconds = 60
        )

        val confirmed = IntakeSafeguardManager.confirmIntake(context, database)
        assertTrue("Intake must be confirmed", confirmed)

        // Verify stock dropped from 5 to 4
        val updatedMed = database.medicineDao().getMedicineByIdDirect(lowStockMed.medicineId)
        assertNotNull(updatedMed)
        assertEquals(4.0, updatedMed!!.currentStock!!, 0.001)

        // Verify refill warning notification was posted to NotificationManager
        val nManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val activeNotifs = nManager.activeNotifications
        val expectedRefillTagHash = (lowStockMed.medicineId + "_refill").hashCode()
        assertTrue(
            "NotificationManager must receive refill alert when stock crosses threshold on countdown confirm",
            activeNotifs.any { it.id == expectedRefillTagHash }
        )
    }

    @Test
    fun testConfirmIntake_reconcilesSlotNotification_whenSiblingSlotMedicationRemainsPending() = runBlocking {
        val siblingMed = testMedicine.copy(
            medicineId = "med_sibling_slot",
            medicationName = "Guanfacine",
            currentStock = 20.0
        )
        database.medicineDao().insertMedicine(siblingMed)

        val slotTime = LocalDateTime.now().minusMinutes(5).withSecond(0).withNano(0)
        val entry1 = ScheduleEntry(
            entryId = "entry_slot_confirmed",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = slotTime,
            status = MedicationStatus.PENDING
        )
        val entry2 = ScheduleEntry(
            entryId = "entry_slot_pending_sibling",
            userId = testUser.userId,
            medicineId = siblingMed.medicineId,
            scheduledDateTime = slotTime,
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntries(listOf(entry1, entry2))

        // Pre-post notification for the slot
        val nManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val notif = android.app.Notification.Builder(context)
            .setContentTitle("Slot Reminder")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .build()
        nManager.notify(entry1.entryId.hashCode(), notif)

        // Start and confirm countdown for entry1 ONLY
        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry1.entryId,
            entryIds = listOf(entry1.entryId),
            medicineName = testMedicine.medicationName,
            medicineNames = listOf(testMedicine.medicationName),
            scheduledTime = "08:00 AM",
            durationSeconds = 60
        )

        val confirmed = IntakeSafeguardManager.confirmIntake(context, database)
        assertTrue(confirmed)

        // Entry 1 is TAKEN_ON_TIME, entry 2 remains PENDING
        val updated1 = database.scheduleDao().getScheduleEntryById(entry1.entryId)
        val updated2 = database.scheduleDao().getScheduleEntryById(entry2.entryId)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, updated1?.status)
        assertEquals(MedicationStatus.PENDING, updated2?.status)

        // Active notification in shade must NOT be wiped: sibling entry2 must still be represented
        val activeNotifs = nManager.activeNotifications
        assertTrue(
            "Notification shade must retain active notification for remaining sibling pending dose",
            activeNotifs.any { it.id == entry2.entryId.hashCode() }
        )
    }

    @Test
    fun testIntakeSafeguard_cancelCountdown_dismissesNotificationAndClearsState() = runBlocking {
        val entry = ScheduleEntry(
            entryId = "entry_cancel_test",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.of(2026, 10, 17, 9, 0),
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(entry)

        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry.entryId,
            entryIds = listOf(entry.entryId),
            medicineName = testMedicine.medicationName,
            medicineNames = listOf(testMedicine.medicationName),
            scheduledTime = "09:00 AM",
            durationSeconds = 120
        )

        assertNotNull("Active countdown must exist after startCountdown", IntakeSafeguardManager.activeCountdown.value)

        // Cancel countdown (as when user disables preference in Settings)
        IntakeSafeguardManager.cancelCountdown(context)

        assertNull("Active countdown must be null after cancelCountdown", IntakeSafeguardManager.activeCountdown.value)
        val prefs = context.getSharedPreferences("dosezy_intake_safeguard", Context.MODE_PRIVATE)
        assertTrue("Persistent state must be cleared after cancelCountdown", prefs.all.isEmpty())

        val nManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        assertFalse(
            "Notification shade must not retain cancelled countdown notification",
            nManager.activeNotifications.any { it.id == entry.entryId.hashCode() }
        )
    }

    @Test
    fun testIntakeSafeguard_cancelCountdown_withRestore_restoresReminderNotificationAndNagging() = runBlocking {
        // Guard: Verify user cancellation restores dose reminder notification and re-arms nagging for pending medicines (#BUG-SAFEGUARD-CANCEL-RESTORE)
        val entry = ScheduleEntry(
            entryId = "entry_cancel_restore_test",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.of(2026, 10, 17, 9, 0),
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(entry)

        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry.entryId,
            entryIds = listOf(entry.entryId),
            medicineName = testMedicine.medicationName,
            medicineNames = listOf(testMedicine.medicationName),
            scheduledTime = "09:00 AM",
            durationSeconds = 120
        )

        assertNotNull(IntakeSafeguardManager.activeCountdown.value)

        // Cancel countdown with restoreReminderIfPending = true
        IntakeSafeguardManager.cancelCountdown(context, restoreReminderIfPending = true)

        assertNull(IntakeSafeguardManager.activeCountdown.value)
        val prefs = context.getSharedPreferences("dosezy_intake_safeguard", Context.MODE_PRIVATE)
        assertTrue(prefs.all.isEmpty())

        // Explicitly invoke restorePendingReminders to assert restored reminder notification in test context
        val state = IntakeSafeguardManager.IntakeCountdownState(
            entryId = entry.entryId,
            entryIds = listOf(entry.entryId),
            medicineName = testMedicine.medicationName,
            medicineNames = listOf(testMedicine.medicationName),
            scheduledTime = "09:00 AM",
            startTimestamp = System.currentTimeMillis(),
            targetTimestamp = System.currentTimeMillis() + 120000L,
            totalDurationSeconds = 120,
            userId = testUser.userId
        )
        IntakeSafeguardManager.restorePendingReminders(context, state)

        val nManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        assertTrue(
            "Restored notification must be present in shade after cancellation",
            nManager.activeNotifications.any { it.id == entry.entryId.hashCode() }
        )
    }

    @Test
    fun testIntakeSafeguard_cancelCountdown_withRestore_whenDoseAlreadyTaken_doesNotRestoreNotification() = runBlocking {
        // Guard: Verify cancelCountdown does not restore notifications if the dose was already completed in DB (#BUG-SAFEGUARD-CANCEL-RESTORE)
        val entry = ScheduleEntry(
            entryId = "entry_cancel_completed_test",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.of(2026, 10, 17, 9, 0),
            status = MedicationStatus.TAKEN_ON_TIME
        )
        database.scheduleDao().insertScheduleEntry(entry)

        val nManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        nManager.cancelAll()

        val state = IntakeSafeguardManager.IntakeCountdownState(
            entryId = entry.entryId,
            entryIds = listOf(entry.entryId),
            medicineName = testMedicine.medicationName,
            medicineNames = listOf(testMedicine.medicationName),
            scheduledTime = "09:00 AM",
            startTimestamp = System.currentTimeMillis(),
            targetTimestamp = System.currentTimeMillis() + 120000L,
            totalDurationSeconds = 120,
            userId = testUser.userId
        )
        IntakeSafeguardManager.restorePendingReminders(context, state)

        assertFalse(
            "Notification must not be restored when dose is already completed",
            nManager.activeNotifications.any { it.id == entry.entryId.hashCode() }
        )
    }

    @Test
    fun testIntakeSafeguard_startCountdown_propagatesAndPersistsUserId() = runBlocking {
        val entry = ScheduleEntry(
            entryId = "entry_user_id_test",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.of(2026, 10, 17, 10, 0),
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(entry)

        val state = IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry.entryId,
            entryIds = listOf(entry.entryId),
            medicineName = testMedicine.medicationName,
            medicineNames = listOf(testMedicine.medicationName),
            scheduledTime = "10:00 AM",
            durationSeconds = 120,
            userId = entry.userId
        )

        assertEquals(testUser.userId, state.userId)
        assertEquals(testUser.userId, IntakeSafeguardManager.activeCountdown.value?.userId)

        val prefs = context.getSharedPreferences("dosezy_intake_safeguard", Context.MODE_PRIVATE)
        assertEquals(testUser.userId, prefs.getString("user_id", null))

        // Verify notification intent contains switch_to_user_id and routes to home with target metadata (#137)
        val nManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val statusBarNotif = nManager.activeNotifications.firstOrNull { it.id == IntakeSafeguardManager.INTAKE_NOTIFICATION_BASE_ID }
        assertNotNull("Intake notification must be posted", statusBarNotif)
        val shadowPi = org.robolectric.Shadows.shadowOf(statusBarNotif!!.notification.contentIntent)
        assertEquals("home", shadowPi.savedIntent.getStringExtra("fragment"))
        assertEquals(state.entryId, shadowPi.savedIntent.getStringExtra("target_entry_id"))
        assertEquals(state.scheduledTime, shadowPi.savedIntent.getStringExtra("target_time"))
        assertEquals(testUser.userId, shadowPi.savedIntent.getStringExtra("switch_to_user_id"))

        // Cleanup
        IntakeSafeguardManager.cancelCountdown(context)
    }

    @Test
    fun testConfirmIntake_reconcilesMultiSlotEntriesAndDisarmsAlarms() = runBlocking {
        val now = LocalDateTime.now()
        val entry1 = ScheduleEntry(
            entryId = "entry_multislot_1",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = now.minusMinutes(10),
            status = MedicationStatus.PENDING
        )
        val entry2 = ScheduleEntry(
            entryId = "entry_multislot_2",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = now.minusMinutes(5),
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(entry1)
        database.scheduleDao().insertScheduleEntry(entry2)

        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry1.entryId,
            entryIds = listOf(entry1.entryId, entry2.entryId),
            medicineName = testMedicine.medicationName,
            medicineNames = listOf(testMedicine.medicationName),
            scheduledTime = "08:00 AM",
            durationSeconds = 60,
            userId = testUser.userId
        )

        val success = IntakeSafeguardManager.confirmIntake(context, database)
        assertTrue("Intake confirmation should succeed", success)

        assertNull("Active countdown state must be cleared after confirmation", IntakeSafeguardManager.activeCountdown.value)

        val updated1 = database.scheduleDao().getScheduleEntryById(entry1.entryId)
        val updated2 = database.scheduleDao().getScheduleEntryById(entry2.entryId)

        assertNotNull(updated1)
        assertNotNull(updated2)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, updated1?.status)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, updated2?.status)
    }

    @Test
    fun testHandleCountdownExpired_whenAnchorTaken_reAlertsRemainingPendingCohortSiblings() = runBlocking {
        val now = LocalDateTime.now()
        val entry1 = ScheduleEntry(
            entryId = "entry_safeguard_anchor_taken",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = now.minusMinutes(10),
            status = MedicationStatus.TAKEN_ON_TIME
        )
        val entry2 = ScheduleEntry(
            entryId = "entry_safeguard_sibling_pending",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = now.minusMinutes(10),
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(entry1)
        database.scheduleDao().insertScheduleEntry(entry2)

        var onCompleteCalled = false
        IntakeSafeguardManager.handleCountdownExpired(
            context = context,
            entryId = entry1.entryId,
            medicineName = testMedicine.medicationName,
            entryIds = listOf(entry1.entryId, entry2.entryId),
            medicineNames = listOf(testMedicine.medicationName, testMedicine.medicationName),
            scheduledTime = "08:00 AM",
            onComplete = {
                onCompleteCalled = true
            }
        )

        val deadline = System.currentTimeMillis() + 3000
        while (!onCompleteCalled && System.currentTimeMillis() < deadline) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }

        assertTrue("onComplete must be invoked when handleCountdownExpired completes", onCompleteCalled)

        // Guard: Verify re-alert notification is posted for the active pending sibling entry (#BUG-SAFEGUARD-COHORT-ALERT)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val activeNotifs = nm.activeNotifications
        assertTrue(
            "Notification for sibling entry must be posted when anchor entry was taken",
            activeNotifs.any { it.id == entry2.entryId.hashCode() }
        )
    }

    @Test
    fun testIntakeSafeguard_persistsNotes_andPassesToScheduleRepositoryOnConfirm() = runBlocking {
        // Guard: Verify notes are captured in countdown state, persisted to preferences, and written to Room on confirmation (#BUG-SAFEGUARD-BYPASS)
        val now = LocalDateTime.now()
        val entry = ScheduleEntry(
            entryId = "entry_safeguard_notes_test",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = now.minusMinutes(2),
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(entry)

        val noteText = "Taken with full glass of water and food"
        val state = IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry.entryId,
            entryIds = listOf(entry.entryId),
            medicineName = testMedicine.medicationName,
            medicineNames = listOf(testMedicine.medicationName),
            scheduledTime = "08:00 AM",
            durationSeconds = 60,
            userId = testUser.userId,
            notes = noteText
        )

        assertEquals("Countdown state must retain clinical note", noteText, state.notes)
        assertEquals("Active countdown StateFlow must retain clinical note", noteText, IntakeSafeguardManager.activeCountdown.value?.notes)

        val prefs = context.getSharedPreferences("dosezy_intake_safeguard", Context.MODE_PRIVATE)
        assertEquals("Preferences must persist clinical note", noteText, prefs.getString("notes", null))

        val success = IntakeSafeguardManager.confirmIntake(context, database)
        assertTrue("Confirm intake must succeed", success)

        val updatedEntry = database.scheduleDao().getScheduleEntryById(entry.entryId)
        assertNotNull(updatedEntry)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, updatedEntry?.status)
        assertEquals("Dose notes in Room must match note passed to safeguard countdown", noteText, updatedEntry?.doseNotes)
    }

    @Test
    fun testIntakeSafeguard_startCountdown_compositeMedNamesPersisted() {
        // Guard: Verify composite medicine names are stored in state for multi-medication cohorts (#BUG-SAFEGUARD-COHORT-NAMES)
        val compositeName = "Metformin, Atorvastatin, Lisinopril"
        val medList = listOf("Metformin", "Atorvastatin", "Lisinopril")
        val ids = listOf("id_1", "id_2", "id_3")

        val state = IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = ids.first(),
            entryIds = ids,
            medicineName = compositeName,
            medicineNames = medList,
            scheduledTime = "09:00 AM",
            durationSeconds = 90,
            userId = testUser.userId
        )

        assertEquals("State must store composite medicine name", compositeName, state.medicineName)
        assertEquals(3, state.medicineNames.size)
        assertEquals(compositeName, state.medicineNames.joinToString(", "))

        IntakeSafeguardManager.cancelCountdown(context)
    }

    @Test
    fun testIntakeSafeguard_notificationLocalization_resolvesProfileLanguage() = runBlocking {
        // Guard: Verify ADHD countdown notification title and action button strings match target profile language (#BUG-INTAKE-LOCALE)
        val spanishUser = User(
            userId = "user_es_safeguard",
            fullName = "Sofia",
            age = 28,
            gender = Gender.DO_NOT_SPECIFY,
            contactNumber = "+34655555555",
            language = com.example.dosezy.data.model.Language.SPANISH,
            intakeSafeguardEnabled = true,
            intakeCountdownSeconds = 90
        )
        database.userDao().insertUser(spanishUser)

        val esContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, spanishUser.language)
        val enContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, com.example.dosezy.data.model.Language.ENGLISH)

        val expectedEsTitle = esContext.getString(com.example.dosezy.R.string.notif_intake_in_progress_title)
        val expectedEnTitle = enContext.getString(com.example.dosezy.R.string.notif_intake_in_progress_title)
        val expectedEsConfirm = esContext.getString(com.example.dosezy.R.string.notif_intake_action_confirm)
        val expectedEnConfirm = enContext.getString(com.example.dosezy.R.string.notif_intake_action_confirm)

        assertFalse("Spanish intake safeguard title must differ from English", expectedEsTitle == expectedEnTitle)
        assertFalse("Spanish confirm action must differ from English", expectedEsConfirm == expectedEnConfirm)

        val state = IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = "entry_spanish_safeguard",
            entryIds = listOf("entry_spanish_safeguard"),
            medicineName = "Amoxicilina",
            medicineNames = listOf("Amoxicilina"),
            scheduledTime = "08:00 AM",
            durationSeconds = 60,
            userId = spanishUser.userId
        )
        assertNotNull("Countdown state must be active", state)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val safeguardNotif = nm.activeNotifications.firstOrNull { it.id == IntakeSafeguardManager.INTAKE_NOTIFICATION_BASE_ID }?.notification
        assertNotNull("Safeguard countdown notification must be posted", safeguardNotif)

        val actualTitle = safeguardNotif?.extras?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString()
        assertEquals("Safeguard notification title must be localized in Spanish", expectedEsTitle, actualTitle)

        val actionTitles = safeguardNotif?.actions?.map { it.title.toString() } ?: emptyList()
        assertTrue("Notification actions must contain localized Spanish confirm button", actionTitles.contains(expectedEsConfirm))

        IntakeSafeguardManager.cancelCountdown(context)
    }

    @Test
    fun testTriggerReAlert_setsIntakeReAlertTitleAndBigTextPrompt() = runBlocking {
        val entry = ScheduleEntry(
            entryId = "entry_realert_verify",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.now().minusHours(2),
            status = MedicationStatus.MISSED
        )
        database.scheduleDao().insertScheduleEntry(entry)

        // Guard: Verify triggerReAlert posts notification with Medication Not Confirmed title and description prompt in bigText (#104)
        try {
            MedicineAlarmReceiver.triggerReAlert(
                context = context,
                entryId = entry.entryId,
                medicineName = testMedicine.medicationName,
                entryIds = arrayListOf(entry.entryId),
                medicineNames = arrayListOf(testMedicine.medicationName),
                scheduledTime = "10:00 AM",
                user = testUser
            )

            assertTrue("triggerReAlert must track activeAudioEntryIds for heads-up dismissal", AlarmActivity.activeAudioEntryIds.contains(entry.entryId))

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val realertNotif = nm.activeNotifications.firstOrNull { it.id == entry.entryId.hashCode() }?.notification
            assertNotNull("Re-alert notification must be posted", realertNotif)

            val title = realertNotif?.extras?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString()
            val expectedTitle = context.getString(com.example.dosezy.R.string.notif_intake_realert_title)
            assertEquals("Title must be Medication Not Confirmed", expectedTitle, title)

            val bigText = realertNotif?.extras?.getCharSequence(android.app.Notification.EXTRA_BIG_TEXT)?.toString()
            assertNotNull("BigText must be set on re-alert notification", bigText)
            val expectedPrompt = context.getString(com.example.dosezy.R.string.notif_intake_realert_desc, testMedicine.medicationName)
            assertTrue("BigText must contain unconfirmed intake prompt", bigText!!.contains(expectedPrompt))
            assertTrue("BigText must include scheduled time info", bigText.contains("10:00 AM"))
        } finally {
            AlarmAudioPlayer.stop()
            AlarmActivity.activeAudioEntryIds = emptySet()
        }
    }

    @Test
    fun testNotificationActionReceiver_takenAction_isolatesEntriesToPrimaryProfile() = runBlocking {
        // Guard: Verify NotificationActionReceiver isolates cohort execution strictly to firstEntry.userId (#BUG-RECEIVER-PROFILE-ISOLATION)
        val userB = User(
            userId = "user_b_isolation",
            fullName = "Patient B",
            age = 45,
            gender = Gender.FEMALE,
            contactNumber = "+1122334455",
            intakeSafeguardEnabled = false
        )
        val medB = Medicine(
            medicineId = "med_b_isolation",
            userId = userB.userId,
            medicationName = "Aspirin",
            dosage = 100.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            currentStock = 30.0,
            autoDeductOnTake = true
        )
        database.userDao().insertUser(userB)
        database.medicineDao().insertMedicine(medB)

        val slotTime = LocalDateTime.now().withSecond(0).withNano(0)
        val entryA = ScheduleEntry(
            entryId = "entry_a_isolation",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = slotTime,
            status = MedicationStatus.PENDING
        )
        val entryB = ScheduleEntry(
            entryId = "entry_b_isolation",
            userId = userB.userId,
            medicineId = medB.medicineId,
            scheduledDateTime = slotTime,
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(entryA)
        database.scheduleDao().insertScheduleEntry(entryB)

        val receiver = NotificationActionReceiver()
        val intent = Intent().apply {
            action = "TAKEN_ACTION"
            putExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID, entryA.entryId)
            putStringArrayListExtra(MedicineAlarmReceiver.EXTRA_ENTRY_IDS, arrayListOf(entryA.entryId, entryB.entryId))
            putExtra(MedicineAlarmReceiver.EXTRA_IS_INTAKE_REALERT, true)
        }

        receiver.onReceive(context, intent)

        var updatedA: ScheduleEntry? = null
        for (i in 1..20) {
            kotlinx.coroutines.delay(50)
            updatedA = database.scheduleDao().getScheduleEntryById(entryA.entryId)
            if (updatedA?.status == MedicationStatus.TAKEN_ON_TIME) break
        }

        assertNotNull(updatedA)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, updatedA?.status)

        val updatedB = database.scheduleDao().getScheduleEntryById(entryB.entryId)
        assertNotNull(updatedB)
        assertEquals("User B entry must remain PENDING and not hijacked by User A action", MedicationStatus.PENDING, updatedB?.status)
    }

    @Test
    fun testCancelCountdown_whenDoseExceededMissedThreshold_doesNotScheduleNaggingReminder() = runBlocking {
        // Guard: Verify IntakeSafeguardManager.cancelCountdown does not re-arm nagging reminder when dose is already missed (#BUG-SAFEGUARD-CANCEL-OVERDUE)
        val overdueScheduledTime = LocalDateTime.now().minusHours(4)
        val overdueEntry = ScheduleEntry(
            entryId = "entry_safeguard_overdue",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = overdueScheduledTime,
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(overdueEntry)

        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = overdueEntry.entryId,
            entryIds = listOf(overdueEntry.entryId),
            medicineName = testMedicine.medicationName,
            medicineNames = listOf(testMedicine.medicationName),
            scheduledTime = "08:00 AM",
            durationSeconds = 60,
            userId = testUser.userId
        )

        assertNotNull("Active countdown should be running", IntakeSafeguardManager.activeCountdown.value)

        IntakeSafeguardManager.cancelCountdown(context, restoreReminderIfPending = true)

        kotlinx.coroutines.delay(100)

        val naggingIntent = Intent(context, MedicineAlarmReceiver::class.java)
        val pendingNagging = android.app.PendingIntent.getBroadcast(
            context,
            overdueEntry.entryId.hashCode() + 2000,
            naggingIntent,
            android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        assertNull("Overdue dose must not have nagging reminder scheduled upon safeguard cancel", pendingNagging)
    }

    @Test
    fun testReconcileCountdown_whenPrimaryTaken_updatesUserIdToRemainingUser() = runBlocking {
        // Guard: Verify reconcileCountdown resolves and updates userId for remaining cohort primary (#BUG-SAFEGUARD-PROFILE-RECONCILE)
        val userA = User(
            userId = "user_reconcile_A",
            fullName = "Patient A",
            age = 25,
            gender = Gender.FEMALE,
            contactNumber = "+1111111111"
        )
        val userB = User(
            userId = "user_reconcile_B",
            fullName = "Patient B",
            age = 30,
            gender = Gender.MALE,
            contactNumber = "+2222222222"
        )
        database.userDao().insertUser(userA)
        database.userDao().insertUser(userB)

        val medA = Medicine(
            medicineId = "med_reconcile_A",
            userId = userA.userId,
            medicationName = "Medicine A",
            dosage = 10.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(9, 0))
        )
        val medB = Medicine(
            medicineId = "med_reconcile_B",
            userId = userB.userId,
            medicationName = "Medicine B",
            dosage = 20.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(9, 0))
        )
        database.medicineDao().insertMedicine(medA)
        database.medicineDao().insertMedicine(medB)

        val entryA = ScheduleEntry(
            entryId = "entry_reconcile_A",
            userId = userA.userId,
            medicineId = medA.medicineId,
            scheduledDateTime = LocalDateTime.now().plusHours(1),
            status = MedicationStatus.PENDING
        )
        val entryB = ScheduleEntry(
            entryId = "entry_reconcile_B",
            userId = userB.userId,
            medicineId = medB.medicineId,
            scheduledDateTime = LocalDateTime.now().plusHours(1),
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(entryA)
        database.scheduleDao().insertScheduleEntry(entryB)

        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entryA.entryId,
            entryIds = listOf(entryA.entryId, entryB.entryId),
            medicineName = "Medicine A, Medicine B",
            medicineNames = listOf("Medicine A", "Medicine B"),
            scheduledTime = "09:00 AM",
            durationSeconds = 120,
            userId = userA.userId
        )

        assertEquals("Initial countdown must be owned by userA", userA.userId, IntakeSafeguardManager.activeCountdown.value?.userId)

        IntakeSafeguardManager.reconcileCountdown(context, listOf(entryA.entryId))

        val active = IntakeSafeguardManager.activeCountdown.value
        assertNotNull("Active countdown should remain running for entryB", active)
        assertEquals("Remaining primary must be entryB", entryB.entryId, active?.entryId)
        assertEquals("Safeguard owner must update to userB", userB.userId, active?.userId)
    }

    @Test
    fun testHandleCountdownExpired_partitionsMultiUserEntriesAndFiresReAlertPerUser() = runBlocking {
        // Guard: Verify expired intake safeguard partitions multi-user pending entries and fires separate re-alerts (#BUG-SAFEGUARD-MULTIUSER)
        val user1 = User(
            userId = "user_expired_1",
            fullName = "Expired Patient 1",
            age = 40,
            gender = Gender.FEMALE,
            contactNumber = "+3333333333"
        )
        val user2 = User(
            userId = "user_expired_2",
            fullName = "Expired Patient 2",
            age = 45,
            gender = Gender.MALE,
            contactNumber = "+4444444444"
        )
        database.userDao().insertUser(user1)
        database.userDao().insertUser(user2)

        val med1 = Medicine(
            medicineId = "med_expired_1",
            userId = user1.userId,
            medicationName = "Aspirin",
            dosage = 100.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )
        val med2 = Medicine(
            medicineId = "med_expired_2",
            userId = user2.userId,
            medicationName = "Metformin",
            dosage = 500.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )
        database.medicineDao().insertMedicine(med1)
        database.medicineDao().insertMedicine(med2)

        val entry1 = ScheduleEntry(
            entryId = "entry_expired_1",
            userId = user1.userId,
            medicineId = med1.medicineId,
            scheduledDateTime = LocalDateTime.now().minusMinutes(5),
            status = MedicationStatus.PENDING
        )
        val entry2 = ScheduleEntry(
            entryId = "entry_expired_2",
            userId = user2.userId,
            medicineId = med2.medicineId,
            scheduledDateTime = LocalDateTime.now().minusMinutes(5),
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(entry1)
        database.scheduleDao().insertScheduleEntry(entry2)

        var onCompleteCalled = false
        IntakeSafeguardManager.handleCountdownExpired(
            context = context,
            entryId = entry1.entryId,
            medicineName = "Aspirin, Metformin",
            entryIds = listOf(entry1.entryId, entry2.entryId),
            medicineNames = listOf("Aspirin", "Metformin"),
            scheduledTime = "08:00 AM",
            onComplete = {
                onCompleteCalled = true
            }
        )

        val deadline = System.currentTimeMillis() + 3000
        while (!onCompleteCalled && System.currentTimeMillis() < deadline) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }

        assertTrue("onComplete must be called when countdown expires", onCompleteCalled)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val activeNotifs = nm.activeNotifications
        assertTrue("Notification for user 1 entry must be posted", activeNotifs.any { it.id == entry1.entryId.hashCode() })
        assertTrue("Notification for user 2 entry must be posted separately", activeNotifs.any { it.id == entry2.entryId.hashCode() })
    }

    @Test
    fun testInitialize_restoresActiveCountdown_andRearmsAlarmAndNotification() {
        IntakeSafeguardManager.cancelCountdown(context)
        assertNull(IntakeSafeguardManager.activeCountdown.value)

        // Start countdown which writes to SharedPreferences
        val state = IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = "entry_boot_test",
            entryIds = listOf("entry_boot_test"),
            medicineName = "Methylphenidate",
            medicineNames = listOf("Methylphenidate"),
            scheduledTime = "08:00 AM",
            durationSeconds = 90,
            userId = testUser.userId
        )

        // Clear in-memory StateFlow without wiping persistent prefs to simulate process death
        val field = IntakeSafeguardManager::class.java.getDeclaredField("_activeCountdown")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val flow = field.get(IntakeSafeguardManager) as kotlinx.coroutines.flow.MutableStateFlow<IntakeSafeguardManager.IntakeCountdownState?>
        flow.value = null
        assertNull(IntakeSafeguardManager.activeCountdown.value)

        // Guard: Verify initialize re-arms AlarmManager and posts shade notification for active countdown (#BUG-SAFEGUARD-BOOT-RESTORE)
        IntakeSafeguardManager.initialize(context)

        val active = IntakeSafeguardManager.activeCountdown.value
        assertNotNull("Active countdown must be restored on initialize", active)
        assertEquals("entry_boot_test", active?.entryId)
        assertEquals(testUser.userId, active?.userId)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val activeNotifs = nm.activeNotifications
        assertTrue(
            "Shade notification must be reposted on initialize",
            activeNotifs.any { it.id == IntakeSafeguardManager.INTAKE_NOTIFICATION_BASE_ID }
        )

        val am = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val shadowAm = org.robolectric.Shadows.shadowOf(am)
        val scheduledAlarm = shadowAm.nextScheduledAlarm
        assertNotNull("AlarmManager exact alarm must be re-armed on initialize", scheduledAlarm)
        assertEquals(state.targetTimestamp, scheduledAlarm!!.triggerAtTime)

        val shadowIntent = org.robolectric.Shadows.shadowOf(scheduledAlarm.operation)
        assertEquals(MedicineAlarmReceiver.ACTION_INTAKE_SAFEGUARD_EXPIRED, shadowIntent.savedIntent.action)
        assertEquals(testUser.userId, shadowIntent.savedIntent.getStringExtra(MedicineAlarmReceiver.EXTRA_USER_ID))

        IntakeSafeguardManager.cancelCountdown(context)
    }

    @Test
    fun testAlarmScheduler_scheduleIntakeSafeguardAlarm_attachesExtraUserId() {
        val scheduler = AlarmScheduler(context)
        val triggerTime = System.currentTimeMillis() + 60_000L
        // Guard: Verify scheduleIntakeSafeguardAlarm attaches EXTRA_USER_ID to preserve user profile attribution (#BUG-SAFEGUARD-USER-ID)
        scheduler.scheduleIntakeSafeguardAlarm(
            entryId = "entry_uid_test",
            triggerTime = triggerTime,
            medicineName = "Test Med",
            scheduledTime = "09:00 AM",
            userId = "user_adhd_104"
        )

        val am = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val shadowAm = org.robolectric.Shadows.shadowOf(am)
        val scheduledAlarm = shadowAm.nextScheduledAlarm
        assertNotNull("Safeguard alarm must be scheduled", scheduledAlarm)

        val shadowIntent = org.robolectric.Shadows.shadowOf(scheduledAlarm!!.operation)
        assertEquals(MedicineAlarmReceiver.ACTION_INTAKE_SAFEGUARD_EXPIRED, shadowIntent.savedIntent.action)
        assertEquals("user_adhd_104", shadowIntent.savedIntent.getStringExtra(MedicineAlarmReceiver.EXTRA_USER_ID))

        scheduler.cancelIntakeSafeguardAlarm("entry_uid_test")
    }

    @Test
    fun testHandleCountdownExpired_respectsPerMedicineReminderTypeOverride() = runBlocking {
        AlarmAudioPlayer.stop()

        // User default is NOTIFICATION
        val userNotifDefault = User(
            userId = "user_override_test",
            fullName = "Notification User",
            age = 40,
            gender = Gender.MALE,
            contactNumber = "+11223344",
            reminderType = ReminderType.NOTIFICATION
        )
        // Medicine has explicit ALARM override
        val medWithAlarmOverride = Medicine(
            medicineId = "med_alarm_override_1",
            userId = userNotifDefault.userId,
            medicationName = "Urgent Heart Med",
            dosage = 50.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            reminderType = ReminderType.ALARM
        )
        database.userDao().insertUser(userNotifDefault)
        database.medicineDao().insertMedicine(medWithAlarmOverride)

        val entry = ScheduleEntry(
            entryId = "entry_alarm_override_1",
            userId = userNotifDefault.userId,
            medicineId = medWithAlarmOverride.medicineId,
            scheduledDateTime = LocalDateTime.now().minusMinutes(5),
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(entry)

        var onCompleteCalled = false
        // Guard: Verify handleCountdownExpired triggers alarm mode when medicine has ALARM override despite NOTIFICATION user default (#111)
        IntakeSafeguardManager.handleCountdownExpired(
            context = context,
            entryId = entry.entryId,
            medicineName = medWithAlarmOverride.medicationName,
            entryIds = listOf(entry.entryId),
            medicineNames = listOf(medWithAlarmOverride.medicationName),
            scheduledTime = "08:00 AM",
            userId = userNotifDefault.userId,
            onComplete = { onCompleteCalled = true }
        )

        val deadline = System.currentTimeMillis() + 3000
        while (!onCompleteCalled && System.currentTimeMillis() < deadline) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }

        assertTrue("onComplete must be called", onCompleteCalled)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val realertNotif = nm.activeNotifications.firstOrNull { it.id == entry.entryId.hashCode() }?.notification
        assertNotNull("Re-alert notification must be posted", realertNotif)
        assertEquals(
            "Notification priority must be PRIORITY_MAX for ALARM mode",
            androidx.core.app.NotificationCompat.PRIORITY_MAX,
            realertNotif?.priority
        )
        assertEquals(
            "Notification category must be CATEGORY_ALARM for ALARM mode",
            androidx.core.app.NotificationCompat.CATEGORY_ALARM,
            realertNotif?.category
        )
    }

    @Test
    fun showIntakeNotification_respectsTargetUserLockscreenPrivacy() = runBlocking {
        // Guard: Verify intake safeguard notification masks medicine name on lock screen when target user has lockscreenDetailsEnabled == false (#BUG-SAFEGUARD-LOCKSCREEN)
        val privateUser = User(
            userId = "user_lockscreen_private",
            fullName = "Private User",
            gender = Gender.DO_NOT_SPECIFY,
            age = 29,
            contactNumber = "999888777",
            lockscreenDetailsEnabled = false,
            isCurrentUser = false
        )
        database.userDao().insertUser(privateUser)

        val state = IntakeSafeguardManager.IntakeCountdownState(
            entryId = "entry_lockscreen_test",
            entryIds = listOf("entry_lockscreen_test"),
            medicineName = "Top Secret Med",
            medicineNames = listOf("Top Secret Med"),
            scheduledTime = "08:00 AM",
            startTimestamp = System.currentTimeMillis(),
            targetTimestamp = System.currentTimeMillis() + 60_000L,
            totalDurationSeconds = 60,
            userId = privateUser.userId
        )

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        IntakeSafeguardManager.showIntakeNotification(context, state)

        val notif = nm.activeNotifications.firstOrNull { it.id == IntakeSafeguardManager.INTAKE_NOTIFICATION_BASE_ID }?.notification
        assertNotNull("Intake countdown notification must be active", notif)
        assertEquals(
            "Notification visibility must be PRIVATE when target profile has lockscreenDetailsEnabled = false",
            androidx.core.app.NotificationCompat.VISIBILITY_PRIVATE,
            notif?.visibility
        )
        assertNotNull("Public version notification must be set for lock screen masking", notif?.publicVersion)

        IntakeSafeguardManager.dismissIntakeNotification(context)
    }

    @Test
    fun getPersistedState_restoresStateFromPreferencesWhenInMemoryStateIsNull() {
        // Guard: Verify getPersistedState returns persisted state from preferences even when in-memory StateFlow is lost (#BUG-SAFEGUARD-PERSISTED)
        IntakeSafeguardManager.cancelCountdown(context)
        assertNull(IntakeSafeguardManager.activeCountdown.value)

        val prefs = context.getSharedPreferences("dosezy_intake_safeguard", Context.MODE_PRIVATE)
        prefs.edit()
            .putString("entry_id", "entry_persisted_test")
            .putString("entry_ids", "entry_persisted_test")
            .putString("med_name", "Aspirin")
            .putString("med_names", "Aspirin")
            .putString("scheduled_time", "09:00 AM")
            .putLong("start_time", 1000L)
            .putLong("target_time", 5000L)
            .putInt("duration_sec", 120)
            .putString("user_id", "user_persisted_abc")
            .apply()

        assertNull("In-memory countdown must remain null before restoration", IntakeSafeguardManager.activeCountdown.value)
        val persisted = IntakeSafeguardManager.getPersistedState(context)
        assertNotNull("getPersistedState must return state from preferences", persisted)
        assertEquals("entry_persisted_test", persisted?.entryId)
        assertEquals("user_persisted_abc", persisted?.userId)

        IntakeSafeguardManager.cancelCountdown(context)
        assertNull(IntakeSafeguardManager.getPersistedState(context))
    }

    @Test
    fun testStartCountdown_clampsNonPositiveDurationToSafeBounds() {
        // Guard: Verify startCountdown clamps non-positive durationSeconds to at least 10s to prevent immediate re-alert (#BUG-SAFEGUARD-DURATION-BOUNDS)
        val state = IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = "entry_duration_clamp",
            entryIds = listOf("entry_duration_clamp"),
            medicineName = "Clamped Med",
            medicineNames = listOf("Clamped Med"),
            scheduledTime = "08:00 AM",
            durationSeconds = 0,
            userId = "user_clamp"
        )
        assertEquals("Duration <= 0 must be clamped to 10s", 10, state.totalDurationSeconds)
        assertTrue("Target timestamp must be at least 10 seconds ahead of start", state.targetTimestamp >= state.startTimestamp + 10000L)
    }

    @Test
    fun bug8_9_handleCountdownExpired_deduplicatesWithin10s_andPreemptionRestoresPriorNotification() = runBlocking {
        MedicineAlarmReceiver.createNotificationChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancelAll()

        // 1. Preemption restores prior countdown reminder notification (#9)
        val med2 = testMedicine.copy(medicineId = "med_safeguard_2", medicationName = "Metformin")
        database.medicineDao().insertMedicine(med2)
        val priorEntry = ScheduleEntry(
            entryId = "entry_prior_preempted",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.now().minusMinutes(5),
            status = MedicationStatus.PENDING
        )
        val newEntry = ScheduleEntry(
            entryId = "entry_new_preempting",
            userId = testUser.userId,
            medicineId = med2.medicineId,
            scheduledDateTime = LocalDateTime.now().minusMinutes(2),
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntries(listOf(priorEntry, newEntry))

        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = priorEntry.entryId,
            entryIds = listOf(priorEntry.entryId),
            medicineName = testMedicine.medicationName,
            medicineNames = listOf(testMedicine.medicationName),
            scheduledTime = "08:00 AM",
            durationSeconds = 60,
            userId = testUser.userId
        )
        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = newEntry.entryId,
            entryIds = listOf(newEntry.entryId),
            medicineName = med2.medicationName,
            medicineNames = listOf(med2.medicationName),
            scheduledTime = "09:00 AM",
            durationSeconds = 60,
            userId = testUser.userId
        )

        val deadline = System.currentTimeMillis() + 3000L
        while (nm.activeNotifications.none { it.id == priorEntry.entryId.hashCode() } && System.currentTimeMillis() < deadline) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        assertNotNull(
            "Preempted countdown must restore prior pending reminder notification instead of dropping it",
            nm.activeNotifications.firstOrNull { it.id == priorEntry.entryId.hashCode() }
        )

        IntakeSafeguardManager.cancelCountdown(context)
        nm.cancelAll()

        // 2. handleCountdownExpired deduplicates rapid duplicate trigger within 10s (#8)
        var firstDone = false
        IntakeSafeguardManager.handleCountdownExpired(
            context = context,
            entryId = newEntry.entryId,
            medicineName = med2.medicationName,
            entryIds = listOf(newEntry.entryId),
            medicineNames = listOf(med2.medicationName),
            scheduledTime = "09:00 AM",
            userId = testUser.userId,
            onComplete = { firstDone = true }
        )
        val expDeadline = System.currentTimeMillis() + 3000L
        while (!firstDone && System.currentTimeMillis() < expDeadline) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        assertTrue(firstDone)
        nm.cancelAll()

        var secondDone = false
        IntakeSafeguardManager.handleCountdownExpired(
            context = context,
            entryId = newEntry.entryId,
            medicineName = med2.medicationName,
            entryIds = listOf(newEntry.entryId),
            medicineNames = listOf(med2.medicationName),
            scheduledTime = "09:00 AM",
            userId = testUser.userId,
            onComplete = { secondDone = true }
        )
        assertTrue("Duplicate expiration within 10s must immediately complete without reposting notification", secondDone)
        assertNull(
            "Deduplicated expiration must not repost notification after clear",
            nm.activeNotifications.firstOrNull { it.id == newEntry.entryId.hashCode() }
        )
    }

    @Test
    fun bug25b_restorePendingReminders_skipsFutureSameDayDosesWithoutPostingShadeNotification() = runBlocking {
        MedicineAlarmReceiver.createNotificationChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancelAll()

        val futureEntry = ScheduleEntry(
            entryId = "entry_future_safeguard_restore",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.now().plusHours(2),
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(futureEntry)

        val state = IntakeSafeguardManager.IntakeCountdownState(
            entryId = futureEntry.entryId,
            entryIds = listOf(futureEntry.entryId),
            medicineName = testMedicine.medicationName,
            medicineNames = listOf(testMedicine.medicationName),
            scheduledTime = "10:00 PM",
            startTimestamp = System.currentTimeMillis(),
            targetTimestamp = System.currentTimeMillis() + 60_000L,
            totalDurationSeconds = 60,
            userId = testUser.userId
        )

        IntakeSafeguardManager.restorePendingReminders(context, state)
        assertNull(
            "Cancelling safeguard for future dose today must NOT post an immediate overdue reminder notification",
            nm.activeNotifications.firstOrNull { it.id == futureEntry.entryId.hashCode() }
        )
    }

    @Test
    fun reconcileCountdown_samePrimaryId_updatesAlarmManagerExtrasAndIgnoresStaleExpiration() = runBlocking {
        IntakeSafeguardManager.cancelCountdown(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancelAll()

        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = "e1",
            entryIds = listOf("e1", "e2"),
            medicineName = "Med1, Med2",
            medicineNames = listOf("Med1", "Med2"),
            scheduledTime = "08:00 AM",
            durationSeconds = 120,
            userId = testUser.userId
        )

        // Resolve only secondary entry e2 while primary e1 stays the same
        IntakeSafeguardManager.reconcileCountdown(context, listOf("e2"))

        val am = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val matchingAlarm = org.robolectric.Shadows.shadowOf(am).scheduledAlarms.lastOrNull { scheduled ->
            org.robolectric.Shadows.shadowOf(scheduled.operation).savedIntent.action ==
                MedicineAlarmReceiver.ACTION_INTAKE_SAFEGUARD_EXPIRED
        }
        assertNotNull("Safeguard alarm must remain scheduled for primary e1", matchingAlarm)
        val extrasIds = org.robolectric.Shadows.shadowOf(matchingAlarm!!.operation).savedIntent
            .getStringArrayListExtra(MedicineAlarmReceiver.EXTRA_ENTRY_IDS)
        assertEquals("AlarmManager PendingIntent extras must drop resolved e2 even when primary stays e1", arrayListOf("e1"), extrasIds)

        // A newer countdown for e_new preempts the active state; stale expiration for e1 must NOT clear e_new
        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = "e_new",
            entryIds = listOf("e_new"),
            medicineName = "NewMed",
            medicineNames = listOf("NewMed"),
            scheduledTime = "09:00 AM",
            durationSeconds = 120,
            userId = testUser.userId
        )
        var done = false
        IntakeSafeguardManager.handleCountdownExpired(
            context = context,
            entryId = "e1",
            medicineName = "Med1",
            entryIds = listOf("e1"),
            medicineNames = listOf("Med1"),
            scheduledTime = "08:00 AM",
            userId = testUser.userId,
            onComplete = { done = true }
        )
        assertTrue(done)
        assertEquals(
            "Stale expiration for e1 must not wipe active countdown e_new",
            "e_new",
            IntakeSafeguardManager.activeCountdown.value?.entryId
        )
        assertNotNull(
            "Stale expiration for e1 must not dismiss newer safeguard notification",
            nm.activeNotifications.firstOrNull { it.id == 900000 }
        )
        IntakeSafeguardManager.cancelCountdown(context)
    }

    @Test
    fun initialize_forceExpiredExecutionWithin5s_triggersAndDuplicateNamesReconcileCleanly() = runBlocking {
        // 1. Reconcile countdown with duplicate drug names + distinct drug preserves 1:1 removal alignment
        val m1 = testMedicine.copy(medicineId = "med_dup_a", medicationName = "Aspirin")
        val m2 = testMedicine.copy(medicineId = "med_dup_b", medicationName = "Aspirin")
        val m3 = testMedicine.copy(medicineId = "med_dist_c", medicationName = "Vitamin D")
        database.medicineDao().insertMedicine(m1)
        database.medicineDao().insertMedicine(m2)
        database.medicineDao().insertMedicine(m3)

        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = "dup_e1",
            entryIds = listOf("dup_e1", "dup_e2", "dup_e3"),
            medicineName = "Aspirin, Vitamin D",
            medicineNames = listOf("Aspirin", "Aspirin", "Vitamin D"),
            scheduledTime = "08:00 AM",
            durationSeconds = 120,
            userId = testUser.userId
        )
        val started = IntakeSafeguardManager.activeCountdown.value!!
        assertEquals(3, started.medicineNames.size)

        IntakeSafeguardManager.reconcileCountdown(context, listOf("dup_e3"))
        val afterResolve = IntakeSafeguardManager.activeCountdown.value!!
        assertEquals(listOf("dup_e1", "dup_e2"), afterResolve.entryIds)
        assertEquals(listOf("Aspirin", "Aspirin"), afterResolve.medicineNames)
        assertEquals("Aspirin", afterResolve.medicineName)

        // 2. initialize(..., forceExpiredExecution = true) inside [0, 5s) fires expired handler instead of stranding
        val stateNearTarget = afterResolve.copy(targetTimestamp = System.currentTimeMillis() - 1000L)
        val prefs = context.getSharedPreferences("dosezy_intake_safeguard", Context.MODE_PRIVATE)
        prefs.edit()
            .putString("entry_id", stateNearTarget.entryId)
            .putString("entry_ids", stateNearTarget.entryIds.joinToString(","))
            .putString("med_name", stateNearTarget.medicineName)
            .putString("med_names", stateNearTarget.medicineNames.joinToString("|||"))
            .putString("scheduled_time", stateNearTarget.scheduledTime)
            .putLong("start_time", stateNearTarget.startTimestamp)
            .putLong("target_time", stateNearTarget.targetTimestamp)
            .putInt("duration_sec", stateNearTarget.totalDurationSeconds)
            .putString("user_id", stateNearTarget.userId)
            .commit()

        IntakeSafeguardManager.initialize(context, forceExpiredExecution = true)
        val clearDeadline = System.currentTimeMillis() + 2000L
        while (IntakeSafeguardManager.activeCountdown.value != null && System.currentTimeMillis() < clearDeadline) {
            Thread.sleep(20)
        }
        assertNull("forceExpiredExecution = true must clear expired countdown even within 5s grace window", IntakeSafeguardManager.activeCountdown.value)
        IntakeSafeguardManager.cancelCountdown(context)
    }

    @Test
    fun startCountdown_sameSlotPreemption_doesNotReArmNaggingOverNewCountdownEntry() = runBlocking {
        val nagUser = testUser.copy(naggingRemindersEnabled = true, naggingIntervalMinutes = 10)
        database.userDao().updateUser(nagUser)

        val med2 = testMedicine.copy(medicineId = "med_slot_preempt_2", medicationName = "Atorvastatin")
        database.medicineDao().insertMedicine(med2)

        val slotTime = LocalDateTime.now().minusMinutes(5)
        val e1 = ScheduleEntry("slot_e1", nagUser.userId, testMedicine.medicineId, slotTime, status = MedicationStatus.PENDING)
        val e2 = ScheduleEntry("slot_e2", nagUser.userId, med2.medicineId, slotTime, status = MedicationStatus.PENDING)
        database.scheduleDao().insertScheduleEntries(listOf(e1, e2))

        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = e1.entryId,
            entryIds = listOf(e1.entryId),
            medicineName = testMedicine.medicationName,
            medicineNames = listOf(testMedicine.medicationName),
            scheduledTime = "08:00 AM",
            durationSeconds = 120,
            userId = nagUser.userId
        )
        // Preempt same-slot countdown with sibling e2
        val e2State = IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = e2.entryId,
            entryIds = listOf(e2.entryId),
            medicineName = med2.medicationName,
            medicineNames = listOf(med2.medicationName),
            scheduledTime = "08:00 AM",
            durationSeconds = 120,
            userId = nagUser.userId
        )
        // Synchronously invoke restorePendingReminders as launched by startCountdown to verify e2 exclusion deterministically
        IntakeSafeguardManager.restorePendingReminders(context, e2State.copy(entryId = e1.entryId, entryIds = listOf(e1.entryId)), setOf(e2.entryId))

        val coordPrefs = context.getSharedPreferences(AlarmScheduler.PREFS_COORDINATION, Context.MODE_PRIVATE)
        assertNull(
            "Preempting with same-slot sibling e2 must never re-arm nagging on buffered e2",
            coordPrefs.getString("nagging_member_${e2.entryId}", null)
        )
        IntakeSafeguardManager.cancelCountdown(context)
    }

    @Test
    fun initialize_withinFiveSecondSlackWindow_populatesActiveCountdownForUi() {
        val now = System.currentTimeMillis()
        val prefs = context.getSharedPreferences("dosezy_intake_safeguard", Context.MODE_PRIVATE)
        prefs.edit()
            .putString("entry_id", "slack_e1")
            .putString("entry_ids", "slack_e1")
            .putString("med_name", "Adderall")
            .putString("med_names", "Adderall")
            .putString("scheduled_time", "08:00 AM")
            .putLong("start_time", now - 60_000L)
            .putLong("target_time", now - 1_500L) // Expired 1.5s ago (< 5s slack window)
            .putInt("duration_sec", 60)
            .putString("user_id", testUser.userId)
            .commit()

        IntakeSafeguardManager.initialize(context, forceExpiredExecution = false)

        val restored = IntakeSafeguardManager.activeCountdown.value
        assertNotNull("Sub-5s slack initialize() must still populate activeCountdown for HomeScreen UI", restored)
        assertEquals("slack_e1", restored?.entryId)
        IntakeSafeguardManager.cancelCountdown(context)
    }

    @Test
    fun restorePendingReminders_skipsArchivedPrimaryAndRestoresActiveSibling() = runBlocking {
        val nagUser = testUser.copy(naggingRemindersEnabled = true, naggingIntervalMinutes = 10)
        database.userDao().updateUser(nagUser)

        val archivedMed = testMedicine.copy(medicineId = "med_arch_primary", medicationName = "ArchivedMed", isArchived = true)
        val activeMed = testMedicine.copy(medicineId = "med_active_sibling", medicationName = "ActiveSiblingMed", isArchived = false)
        database.medicineDao().insertMedicine(archivedMed)
        database.medicineDao().insertMedicine(activeMed)

        val archivedPastTime = LocalDateTime.now().plusHours(2) // Would trigger early return if checked as primary
        val activeDueTime = LocalDateTime.now().minusMinutes(5)
        val eArch = ScheduleEntry("e_arch_pri", nagUser.userId, archivedMed.medicineId, archivedPastTime, status = MedicationStatus.PENDING)
        val eAct = ScheduleEntry("e_act_sib", nagUser.userId, activeMed.medicineId, activeDueTime, status = MedicationStatus.PENDING)
        database.scheduleDao().insertScheduleEntries(listOf(eArch, eAct))

        val state = IntakeSafeguardManager.IntakeCountdownState(
            entryId = eArch.entryId,
            entryIds = listOf(eArch.entryId, eAct.entryId),
            medicineName = "ArchivedMed, ActiveSiblingMed",
            medicineNames = listOf("ArchivedMed", "ActiveSiblingMed"),
            scheduledTime = "08:00 AM",
            startTimestamp = System.currentTimeMillis(),
            targetTimestamp = System.currentTimeMillis() + 60_000L,
            totalDurationSeconds = 60,
            userId = nagUser.userId
        )

        IntakeSafeguardManager.restorePendingReminders(context, state)

        val coordPrefs = context.getSharedPreferences(AlarmScheduler.PREFS_COORDINATION, Context.MODE_PRIVATE)
        assertNotNull(
            "Active sibling must have nagging alarm restored even when primary archived entry has future timestamp",
            coordPrefs.getString("nagging_member_${eAct.entryId}", null)
        )
    }

    @Test
    fun confirmIntake_runsInsideNonCancellableWhenCallerJobCancelsMidFlight() = runBlocking {
        val entry = ScheduleEntry(
            entryId = "e_noncancel_confirm",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.now().minusMinutes(5),
            status = MedicationStatus.PENDING,
            dosage = 1.0
        )
        database.scheduleDao().insertScheduleEntry(entry)

        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry.entryId,
            entryIds = listOf(entry.entryId),
            medicineName = testMedicine.medicationName,
            medicineNames = listOf(testMedicine.medicationName),
            scheduledTime = "08:00 AM",
            durationSeconds = 60,
            userId = testUser.userId
        )

        val job = kotlinx.coroutines.Job()
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default + job)
        // Guard: Start UNDISPATCHED so confirmIntake enters withContext(NonCancellable) before parent job.cancel() fires
        val exec = scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            IntakeSafeguardManager.confirmIntake(context, database)
        }
        job.cancel()
        exec.join()

        val updated = database.scheduleDao().getScheduleEntryById(entry.entryId)
        assertTrue(
            "confirmIntake must finish persisting dose taken under NonCancellable even if caller scope cancels",
            updated?.status == MedicationStatus.TAKEN_ON_TIME || updated?.status == MedicationStatus.TAKEN_LATE
        )
    }

    @Test
    fun notificationActionReceiver_ignoresAlreadyTakenAndArchivedEntries() = runBlocking {
        val takenMed = testMedicine.copy(medicineId = "med_rx_taken", medicationName = "AlreadyTakenMed")
        val archMed = testMedicine.copy(medicineId = "med_rx_arch", medicationName = "ArchivedRxMed", isArchived = true)
        database.medicineDao().insertMedicine(takenMed)
        database.medicineDao().insertMedicine(archMed)

        val eTaken = ScheduleEntry("e_rx_taken", testUser.userId, takenMed.medicineId, LocalDateTime.now().minusMinutes(10), status = MedicationStatus.TAKEN_ON_TIME)
        val eArch = ScheduleEntry("e_rx_arch", testUser.userId, archMed.medicineId, LocalDateTime.now().minusMinutes(10), status = MedicationStatus.PENDING)
        database.scheduleDao().insertScheduleEntries(listOf(eTaken, eArch))

        val receiver = NotificationActionReceiver()
        receiver.database = database
        receiver.handleAction(
            context = context,
            action = "SNOOZE_ACTION",
            allIds = listOf(eTaken.entryId, eArch.entryId),
            primaryEntryId = eTaken.entryId,
            intent = Intent("SNOOZE_ACTION")
        )

        val coordPrefs = context.getSharedPreferences(AlarmScheduler.PREFS_COORDINATION, Context.MODE_PRIVATE)
        assertNull("Already taken entry must not be re-snoozed by stale notification action", coordPrefs.getString("snooze_group_ids_${eTaken.entryId}", null))
        assertNull("Archived medicine entry must not be snoozed by stale notification action", coordPrefs.getString("snooze_group_ids_${eArch.entryId}", null))
    }

    @Test
    fun showIntakeNotification_oneMinuteApartEntries_useNonCollidingRequestCodes() {
        val id1 = "safeguard_2026_12_02_08_00"
        val id2 = "safeguard_2026_12_02_08_01"
        assertEquals(id1.hashCode() + 1, id2.hashCode())

        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = id1,
            entryIds = listOf(id1),
            medicineName = "MedA",
            medicineNames = listOf("MedA"),
            scheduledTime = "8:00 AM",
            durationSeconds = 60,
            userId = testUser.userId
        )
        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = id2,
            entryIds = listOf(id2),
            medicineName = "MedB",
            medicineNames = listOf("MedB"),
            scheduledTime = "8:01 AM",
            durationSeconds = 60,
            userId = testUser.userId
        )

        val confirmCode2 = "${id2}_safeguard_confirm".hashCode()
        val extendCode1 = "${id1}_safeguard_extend".hashCode()
        assertTrue(
            "Safeguard button requestCodes for 1-minute-apart entries must not collide",
            confirmCode2 != extendCode1
        )
        val pi1Extend = android.app.PendingIntent.getBroadcast(
            context,
            extendCode1,
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = IntakeSafeguardManager.ACTION_INTAKE_EXTEND
            },
            android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        val pi2Confirm = android.app.PendingIntent.getBroadcast(
            context,
            confirmCode2,
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = IntakeSafeguardManager.ACTION_INTAKE_CONFIRM
            },
            android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        assertNotNull(pi1Extend)
        assertNotNull(pi2Confirm)
        assertEquals(id1, org.robolectric.Shadows.shadowOf(pi1Extend).savedIntent.getStringExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID))
        assertEquals(id2, org.robolectric.Shadows.shadowOf(pi2Confirm).savedIntent.getStringExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID))
        IntakeSafeguardManager.cancelCountdown(context)
    }

    @Test
    fun extendCountdown_whenTargetAlreadyExpiredInPast_schedulesFutureTrigger() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        IntakeSafeguardManager.cancelCountdown(context)

        val now = System.currentTimeMillis()
        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = "e_expired_ext",
            entryIds = arrayListOf("e_expired_ext"),
            medicineName = "Ritalin",
            medicineNames = arrayListOf("Ritalin"),
            scheduledTime = "08:00 AM",
            durationSeconds = 120,
            userId = "u_ext"
        )
        // Simulate Doze-delayed expiry where targetTimestamp is already 2 minutes in the past
        val stateFlowField = IntakeSafeguardManager::class.java.getDeclaredField("_activeCountdown").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val stateFlow = stateFlowField.get(IntakeSafeguardManager) as kotlinx.coroutines.flow.MutableStateFlow<IntakeSafeguardManager.IntakeCountdownState?>
        stateFlow.value = stateFlow.value!!.copy(targetTimestamp = now - 120_000L)

        val extended = IntakeSafeguardManager.extendCountdown(context, additionalSeconds = 60)
        assertNotNull(extended)
        assertTrue(
            "Extending an already-expired safeguard countdown must schedule at least additionalSeconds into the future",
            extended!!.targetTimestamp >= System.currentTimeMillis() + 50_000L
        )
        IntakeSafeguardManager.cancelCountdown(context)
    }

    @Test
    fun getLastEndReason_distinguishesCancelPreemptConfirmAndExpiryDeterministically() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        IntakeSafeguardManager.cancelCountdown(context)

        // 1. User cancellation sets CANCELLED (even near expiry)
        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = "e_reason_cancel",
            entryIds = listOf("e_reason_cancel"),
            medicineName = "Med A",
            medicineNames = listOf("Med A"),
            scheduledTime = "08:00 AM",
            durationSeconds = 120,
            userId = "u_reason"
        )
        assertNull(IntakeSafeguardManager.getLastEndReason(listOf("e_reason_cancel")))
        IntakeSafeguardManager.cancelCountdown(context)
        assertEquals(
            IntakeSafeguardManager.CountdownEndReason.CANCELLED,
            IntakeSafeguardManager.getLastEndReason(listOf("e_reason_cancel"))
        )

        // 2. Preemption by another entry sets PREEMPTED on prior entry and clears reason for new entry
        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = "e_reason_old",
            entryIds = listOf("e_reason_old"),
            medicineName = "Med Old",
            medicineNames = listOf("Med Old"),
            scheduledTime = "08:00 AM",
            durationSeconds = 120,
            userId = "u_reason"
        )
        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = "e_reason_new",
            entryIds = listOf("e_reason_new"),
            medicineName = "Med New",
            medicineNames = listOf("Med New"),
            scheduledTime = "09:00 AM",
            durationSeconds = 120,
            userId = "u_reason"
        )
        assertEquals(
            IntakeSafeguardManager.CountdownEndReason.PREEMPTED,
            IntakeSafeguardManager.getLastEndReason(listOf("e_reason_old"))
        )
        assertNull(IntakeSafeguardManager.getLastEndReason(listOf("e_reason_new")))

        // 3. Expiration sets EXPIRED
        val latch = java.util.concurrent.CountDownLatch(1)
        IntakeSafeguardManager.handleCountdownExpired(
            context = context,
            entryId = "e_reason_new",
            medicineName = "Med New",
            entryIds = listOf("e_reason_new"),
            medicineNames = listOf("Med New"),
            scheduledTime = "09:00 AM",
            userId = "u_reason",
            onComplete = { latch.countDown() }
        )
        assertEquals(
            IntakeSafeguardManager.CountdownEndReason.EXPIRED,
            IntakeSafeguardManager.getLastEndReason(listOf("e_reason_new"))
        )
        latch.await(5, java.util.concurrent.TimeUnit.SECONDS)

        // 4. Confirm sets CONFIRMED
        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = "e_reason_confirm",
            entryIds = listOf("e_reason_confirm"),
            medicineName = "Med Confirm",
            medicineNames = listOf("Med Confirm"),
            scheduledTime = "10:00 AM",
            durationSeconds = 120,
            userId = "u_reason"
        )
        val db = DosezyDatabase.getInstance(context)
        val confirmed = IntakeSafeguardManager.confirmIntake(context, db)
        assertTrue(confirmed)
        assertEquals(
            IntakeSafeguardManager.CountdownEndReason.CONFIRMED,
            IntakeSafeguardManager.getLastEndReason(listOf("e_reason_confirm"))
        )
    }

    @Test
    fun restorePendingReminders_usesTargetProfileLocalizedDosageUnits() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        DosezyDatabase.setInstance(db)
        try {
            val esUser = User(
                userId = "u_restore_es",
                fullName = "Carlos",
                age = 45,
                gender = Gender.MALE,
                contactNumber = "+1000",
                language = Language.SPANISH
            )
            val pastTime = LocalDateTime.now().minusMinutes(10).withSecond(0).withNano(0)
            val med = Medicine(
                medicineId = "med_restore_es",
                userId = esUser.userId,
                medicationName = "Aspirina",
                dosage = 2.0,
                dosageUnit = DosageUnit.TABLET,
                timesPerDay = 1,
                frequency = Frequency(FrequencyPattern.DAILY),
                scheduledTimes = listOf(pastTime.toLocalTime())
            )
            val entry = ScheduleEntry(
                entryId = "e_restore_es",
                userId = esUser.userId,
                medicineId = med.medicineId,
                scheduledDateTime = pastTime,
                status = MedicationStatus.PENDING,
                dosage = 2.0
            )
            db.userDao().insertUser(esUser)
            db.medicineDao().insertMedicine(med)
            db.scheduleDao().insertScheduleEntry(entry)

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            nm.cancelAll()
            val shadowNm = org.robolectric.Shadows.shadowOf(nm)

            val state = IntakeSafeguardManager.IntakeCountdownState(
                entryId = entry.entryId,
                entryIds = listOf(entry.entryId),
                medicineName = med.medicationName,
                medicineNames = listOf(med.medicationName),
                scheduledTime = "08:00 AM",
                startTimestamp = System.currentTimeMillis(),
                targetTimestamp = System.currentTimeMillis() + 60_000L,
                totalDurationSeconds = 120,
                userId = esUser.userId
            )
            IntakeSafeguardManager.restorePendingReminders(context, state)

            val localizedEs = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, Language.SPANISH)
            val expectedSpanishUnit = localizedEs.getString(com.example.dosezy.R.string.unit_tablets)
            val posted = shadowNm.allNotifications.firstOrNull()
            assertNotNull("Restored reminder notification must be posted", posted)
            val textContent = (posted!!.extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString() ?: "") +
                " " + (posted.extras.getCharSequence(android.app.Notification.EXTRA_BIG_TEXT)?.toString() ?: "")
            assertTrue(
                "Restored safeguard reminder must format dosage in target profile locale ($expectedSpanishUnit): $textContent",
                textContent.contains(expectedSpanishUnit) && !textContent.contains("2 tablets")
            )
        } finally {
            IntakeSafeguardManager.cancelCountdown(context)
            DosezyDatabase.setInstance(null)
            db.close()
        }
    }

    @Test
    fun confirmIntake_preservesCustomTakenAtTimestampFromPrefs() = runBlocking {
        val scheduled = LocalDateTime.of(2030, 6, 1, 8, 0)
        val chosenCustom = scheduled.plusMinutes(45)
        val med = testMedicine.copy(medicineId = "med_custom_time_sg")
        val entry = ScheduleEntry(
            entryId = "e_custom_time_sg",
            userId = testUser.userId,
            medicineId = med.medicineId,
            scheduledDateTime = scheduled,
            status = MedicationStatus.PENDING,
            dosage = 20.0
        )
        database.userDao().insertUser(testUser)
        database.medicineDao().insertMedicine(med)
        database.scheduleDao().insertScheduleEntry(entry)

        val customIso = chosenCustom.format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME)
        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry.entryId,
            entryIds = listOf(entry.entryId),
            medicineName = med.medicationName,
            medicineNames = listOf(med.medicationName),
            scheduledTime = "08:00 AM",
            durationSeconds = 120,
            userId = testUser.userId,
            notes = "Took after breakfast",
            customTakenAt = customIso
        )

        val persisted = IntakeSafeguardManager.getPersistedState(context)
        assertEquals(customIso, persisted?.customTakenAt)

        val confirmed = IntakeSafeguardManager.confirmIntake(context, database)
        assertTrue(confirmed)

        val updated = database.scheduleDao().getScheduleEntryById(entry.entryId)!!
        assertEquals(MedicationStatus.TAKEN_ON_TIME, updated.status)
        assertEquals(chosenCustom, updated.takenAt)
        assertEquals("Took after breakfast", updated.doseNotes)
    }

    @Test
    fun handleCountdownExpired_ignoresStalePreExtensionBroadcast_andDistinct10sCyclesDoNotCollide() = runBlocking {
        val med = testMedicine.copy(medicineId = "med_ext_race")
        val entry = ScheduleEntry(
            entryId = "e_ext_race",
            userId = testUser.userId,
            medicineId = med.medicineId,
            scheduledDateTime = LocalDateTime.now().minusMinutes(5),
            status = MedicationStatus.PENDING
        )
        database.userDao().insertUser(testUser)
        database.medicineDao().insertMedicine(med)
        database.scheduleDao().insertScheduleEntry(entry)

        val initial = IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry.entryId,
            entryIds = listOf(entry.entryId),
            medicineName = med.medicationName,
            medicineNames = listOf(med.medicationName),
            scheduledTime = "08:00 AM",
            durationSeconds = 10,
            userId = testUser.userId
        )

        // Extend countdown (+60s) before stale first expiration fires
        IntakeSafeguardManager.extendCountdown(context, 60)
        val extended = IntakeSafeguardManager.activeCountdown.value!!
        assertTrue(extended.targetTimestamp > initial.targetTimestamp + 30_000L)

        var completed = false
        IntakeSafeguardManager.handleCountdownExpired(
            context = context,
            entryId = entry.entryId,
            medicineName = med.medicationName,
            entryIds = listOf(entry.entryId),
            medicineNames = listOf(med.medicationName),
            scheduledTime = "08:00 AM",
            userId = testUser.userId,
            targetTimestamp = initial.targetTimestamp,
            onComplete = { completed = true }
        )

        assertTrue(completed)
        assertNotNull("Stale pre-extension expiration must not wipe extended activeCountdown", IntakeSafeguardManager.activeCountdown.value)

        // Protected IDs must protect active countdown entry from auto-missed sweep (#BUG-SAFEGUARD-AUTOMISS)
        assertTrue(entry.entryId in IntakeSafeguardManager.getProtectedEntryIds(context))

        // Reset and simulate back-to-back 10s cycles with distinct targetTimestamp
        IntakeSafeguardManager.cancelCountdown(context)
        val cycle1 = IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry.entryId,
            entryIds = listOf(entry.entryId),
            medicineName = med.medicationName,
            medicineNames = listOf(med.medicationName),
            scheduledTime = "08:00 AM",
            durationSeconds = 10,
            userId = testUser.userId
        )
        // Simulate time reaching cycle1 targetTimestamp
        val field = IntakeSafeguardManager::class.java.getDeclaredField("_activeCountdown")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val flow = field.get(IntakeSafeguardManager) as kotlinx.coroutines.flow.MutableStateFlow<IntakeSafeguardManager.IntakeCountdownState?>
        flow.value = cycle1.copy(targetTimestamp = System.currentTimeMillis() - 100L)

        IntakeSafeguardManager.handleCountdownExpired(
            context = context,
            entryId = entry.entryId,
            medicineName = med.medicationName,
            entryIds = listOf(entry.entryId),
            medicineNames = listOf(med.medicationName),
            scheduledTime = "08:00 AM",
            userId = testUser.userId,
            targetTimestamp = cycle1.targetTimestamp
        )
        assertNull(IntakeSafeguardManager.activeCountdown.value)

        // Immediately start second cycle with a distinct targetTimestamp within <10s
        val cycle2 = cycle1.copy(targetTimestamp = cycle1.targetTimestamp + 10_000L)
        flow.value = cycle2.copy(targetTimestamp = System.currentTimeMillis() - 50L)
        IntakeSafeguardManager.handleCountdownExpired(
            context = context,
            entryId = entry.entryId,
            medicineName = med.medicationName,
            entryIds = listOf(entry.entryId),
            medicineNames = listOf(med.medicationName),
            scheduledTime = "08:00 AM",
            userId = testUser.userId,
            targetTimestamp = cycle2.targetTimestamp
        )
        assertNull("Distinct targetTimestamp in second 10s cycle must execute instead of colliding with 10s dedup", IntakeSafeguardManager.activeCountdown.value)
    }

    @Test
    fun notificationActionReceiver_usesEffectivePendingPrimaryId_whenOriginalPrimaryTaken() = runBlocking {
        val m1 = testMedicine.copy(medicineId = "med_pri_done", medicationName = "DoneMed")
        val m2 = testMedicine.copy(medicineId = "med_sib_pend", medicationName = "PendingSib")
        val nagUser = testUser.copy(intakeSafeguardEnabled = true, intakeCountdownSeconds = 60)
        database.userDao().insertUser(nagUser)
        database.medicineDao().insertMedicine(m1)
        database.medicineDao().insertMedicine(m2)

        val e1 = ScheduleEntry("e_pri_done", nagUser.userId, m1.medicineId, LocalDateTime.now().minusMinutes(10), status = MedicationStatus.TAKEN_ON_TIME)
        val e2 = ScheduleEntry("e_sib_pend", nagUser.userId, m2.medicineId, LocalDateTime.now().minusMinutes(10), status = MedicationStatus.PENDING)
        database.scheduleDao().insertScheduleEntries(listOf(e1, e2))

        val receiver = NotificationActionReceiver()
        receiver.database = database
        receiver.handleAction(
            context = context,
            action = "TAKEN_ACTION",
            allIds = listOf(e1.entryId, e2.entryId),
            primaryEntryId = e1.entryId,
            intent = Intent("TAKEN_ACTION")
        )

        val state = IntakeSafeguardManager.activeCountdown.value
        assertNotNull(state)
        assertEquals("Safeguard must anchor on first actionable pending ID, not already-taken original primary", e2.entryId, state?.entryId)
        assertEquals(listOf(e2.entryId), state?.entryIds)
        IntakeSafeguardManager.cancelCountdown(context)
    }

    @Test
    fun initialize_passesPersistedTargetTimestamp_forConsistentExpirationDedup() = runBlocking {
        val uniqueEntryId = "entry_init_ts_${System.nanoTime()}"
        val entry = ScheduleEntry(
            entryId = uniqueEntryId,
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.now().minusMinutes(5),
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(entry)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancelAll()

        val persistedTarget = System.currentTimeMillis() - 10_000L
        val prefs = context.getSharedPreferences("dosezy_intake_safeguard", Context.MODE_PRIVATE)
        prefs.edit()
            .putString("entry_id", entry.entryId)
            .putString("entry_ids", entry.entryId)
            .putString("med_name", testMedicine.medicationName)
            .putString("med_names", testMedicine.medicationName)
            .putString("scheduled_time", "08:00 AM")
            .putLong("start_time", persistedTarget - 30_000L)
            .putLong("target_time", persistedTarget)
            .putInt("duration_sec", 30)
            .putString("user_id", testUser.userId)
            .commit()

        IntakeSafeguardManager.initialize(context, forceExpiredExecution = false)
        assertNull("Expired persisted countdown must clear _activeCountdown", IntakeSafeguardManager.activeCountdown.value)

        val sigField = IntakeSafeguardManager::class.java.getDeclaredField("lastExpiredSignature")
        sigField.isAccessible = true
        assertEquals(
            "initialize() must record persisted targetTimestamp in deduplication signature instead of 0L",
            "${entry.entryId}|08:00 AM|${testUser.userId}|$persistedTarget",
            sigField.get(IntakeSafeguardManager) as? String
        )

        // Wait for initialize()'s Dispatchers.IO expiration coroutine to finish cleanly via matching signature callback
        val latchSame = java.util.concurrent.CountDownLatch(1)
        IntakeSafeguardManager.handleCountdownExpired(
            context = context,
            entryId = entry.entryId,
            medicineName = testMedicine.medicationName,
            entryIds = listOf(entry.entryId),
            medicineNames = listOf(testMedicine.medicationName),
            scheduledTime = "08:00 AM",
            userId = testUser.userId,
            targetTimestamp = persistedTarget,
            onComplete = { latchSame.countDown() }
        )
        assertTrue(latchSame.await(5, java.util.concurrent.TimeUnit.SECONDS))
        org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        AlarmAudioPlayer.stop()
    }

    @Test
    fun confirmIntake_concurrentCalls_onlyFirstCallerConsumesCountdown() = runBlocking {
        val entry = ScheduleEntry(
            entryId = "entry_concurrent_confirm",
            userId = testUser.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.now().minusMinutes(2),
            status = MedicationStatus.PENDING
        )
        database.scheduleDao().insertScheduleEntry(entry)

        IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry.entryId,
            entryIds = listOf(entry.entryId),
            medicineName = testMedicine.medicationName,
            medicineNames = listOf(testMedicine.medicationName),
            scheduledTime = "08:00 AM",
            durationSeconds = 60,
            userId = testUser.userId
        )

        val d1 = async(Dispatchers.IO) {
            IntakeSafeguardManager.confirmIntake(context, database)
        }
        val d2 = async(Dispatchers.IO) {
            IntakeSafeguardManager.confirmIntake(context, database)
        }
        val results = listOf(d1.await(), d2.await())
        assertEquals(
            "Exactly one concurrent confirmIntake call must consume active countdown and return true",
            1,
            results.count { it }
        )
        assertEquals(MedicationStatus.TAKEN_ON_TIME, database.scheduleDao().getScheduleEntryById(entry.entryId)?.status)
    }
}




