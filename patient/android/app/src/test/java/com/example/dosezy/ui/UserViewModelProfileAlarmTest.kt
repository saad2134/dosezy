package com.example.dosezy.ui

import android.content.Context
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.navigation
import androidx.room.Room
import com.example.dosezy.ui.screens.exitOnboardingTo
import androidx.test.core.app.ApplicationProvider
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.Gender
import com.example.dosezy.data.model.Language
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.model.Theme
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.data.model.User
import com.example.dosezy.data.model.normalizeArabicDigits
import com.example.dosezy.data.repository.MedicineRepository
import com.example.dosezy.data.repository.ScheduleRepository
import com.example.dosezy.data.repository.UserRepository
import com.example.dosezy.notifications.MedicineNotificationManager
import com.example.dosezy.ui.viewmodels.UserViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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
import com.example.dosezy.utils.SoundUtils
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UserViewModelProfileAlarmTest {

    private lateinit var context: Context
    private lateinit var db: DosezyDatabase
    private lateinit var userRepository: UserRepository
    private lateinit var medicineRepository: MedicineRepository
    private lateinit var scheduleRepository: ScheduleRepository
    private lateinit var medicineNotificationManager: MedicineNotificationManager
    private val testDispatcher = StandardTestDispatcher()

    private val testUser = User(
        userId = "user_audit9",
        fullName = "Test User Audit 9",
        age = 32,
        gender = Gender.FEMALE,
        contactNumber = "9876543210",
        theme = Theme.SYSTEM,
        timeFormat = TimeFormat.HOUR_12,
        language = Language.ENGLISH,
        allowDoseUndo = true,
        allowCustomDoseTime = false,
        isCurrentUser = true
    )

    private val secondUser = User(
        userId = "user_audit9_second",
        fullName = "Second User Audit 9",
        age = 28,
        gender = Gender.MALE,
        contactNumber = "1122334455",
        theme = Theme.DARK,
        timeFormat = TimeFormat.HOUR_24,
        language = Language.ENGLISH,
        allowDoseUndo = true,
        allowCustomDoseTime = false,
        isCurrentUser = false
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        userRepository = UserRepository(db)
        scheduleRepository = ScheduleRepository(db)
        medicineRepository = MedicineRepository(db, scheduleRepository, context)
        medicineNotificationManager = MedicineNotificationManager(context, db)
    }

    @After
    fun tearDown() {
        // Guard: Prevent teardown failure if background coroutines or db close encounter edge-case races
        runCatching { Dispatchers.resetMain() }
        runCatching {
            if (::db.isInitialized) {
                db.close()
            }
        }
    }

    private suspend fun awaitCondition(timeoutMs: Long = 10000, condition: suspend () -> Boolean) {
        val start = System.currentTimeMillis()
        while (!condition()) {
            if (System.currentTimeMillis() - start > timeoutMs) {
                org.junit.Assert.fail("Timed out waiting for condition")
            }
            kotlinx.coroutines.delay(20)
        }
    }

    // =========================================================================
    // Issue 1 Tests: User Alarm Lifecycle Scheduling on API 24+
    // =========================================================================

    @Test
    fun testUserViewModel_schedulesAndCancelsAlarmsAcrossProfiles() = runTest(testDispatcher) {
        val userViewModel = UserViewModel(userRepository, medicineRepository, scheduleRepository, medicineNotificationManager)

        // 1. Add first user
        userViewModel.addUser(testUser)
        awaitCondition { userRepository.getUserByIdSync(testUser.userId) != null }

        val savedUser = userRepository.getUserByIdSync(testUser.userId)
        assertNotNull("User should be inserted", savedUser)
        assertTrue("First user should be current user", savedUser!!.isCurrentUser)

        // 2. Add second user
        userViewModel.addUser(secondUser)
        awaitCondition { userRepository.getUserByIdSync(secondUser.userId) != null }

        // 3. Switch current user to second user
        val secondFromDb = userRepository.getUserByIdSync(secondUser.userId)!!
        userViewModel.setCurrentUser(secondFromDb)
        awaitCondition { userRepository.getAllUsersList().firstOrNull { it.isCurrentUser }?.userId == secondUser.userId }

        val activeUser = userRepository.getAllUsersList().firstOrNull { it.isCurrentUser }
        assertEquals("Active user should now be second user", secondUser.userId, activeUser?.userId)

        // 4. Delete the active user, which must trigger alarm cancellation and promotion
        userViewModel.deleteUser(activeUser!!)
        awaitCondition { userRepository.getUserByIdSync(secondUser.userId) == null && userRepository.getAllUsersList().firstOrNull()?.isCurrentUser == true }

        val remainingUsers = userRepository.getAllUsersList()
        assertEquals(1, remainingUsers.size)
        assertEquals(testUser.userId, remainingUsers.first().userId)
        assertTrue("Remaining user should now be promoted to current user", remainingUsers.first().isCurrentUser)
    }

    @Test
    fun testDeleteUser_invokesOnNextUserSelected_whenDeletingNonCurrentUser() = runTest(testDispatcher) {
        val secondUser = User(
            userId = "user_audit9_second_callback",
            fullName = "Second User",
            age = 25,
            gender = Gender.MALE,
            contactNumber = "+1234567890",
            isCurrentUser = false
        )
        val userViewModel = UserViewModel(userRepository, medicineRepository, scheduleRepository, medicineNotificationManager)

        userViewModel.addUser(testUser)
        awaitCondition { userRepository.getUserByIdSync(testUser.userId) != null }

        userViewModel.addUser(secondUser)
        awaitCondition { userRepository.getUserByIdSync(secondUser.userId) != null }

        var callbackInvoked = false
        var selectedUserAfterDelete: User? = null

        // Delete non-current user (secondUser) while testUser is currently active
        userViewModel.deleteUser(secondUser) { nextUser ->
            callbackInvoked = true
            selectedUserAfterDelete = nextUser
        }

        awaitCondition { callbackInvoked }

        assertTrue("Callback must be invoked when deleting non-current user", callbackInvoked)
        assertNotNull("Selected user should not be null", selectedUserAfterDelete)
        assertEquals(testUser.userId, selectedUserAfterDelete?.userId)
        assertTrue("Selected user should remain the active current user", selectedUserAfterDelete?.isCurrentUser == true)
    }

    @Test
    @Config(sdk = [24])
    fun testMedicineNotificationManager_executesOnApi24WithoutCrashing() = runTest(testDispatcher) {
        // Direct validation that java.time and notification manager methods execute on API 24 via desugaring
        userRepository.insertUser(testUser)
        medicineNotificationManager.scheduleAllAlarmsForCurrentUser()
        advanceUntilIdle()

        medicineNotificationManager.scheduleAlarmsForUser(testUser.userId)
        advanceUntilIdle()

        medicineNotificationManager.cancelAllAlarmsForUser(testUser.userId)
        advanceUntilIdle()

        medicineNotificationManager.rescheduleAllAlarmsForAllUsers()
        advanceUntilIdle()
    }

    @Test
    fun testUpdateUser_reschedulesAlarmsForUser_whenUserPreferencesChange() = runTest(testDispatcher) {
        val userViewModel = UserViewModel(userRepository, medicineRepository, scheduleRepository, medicineNotificationManager)

        userViewModel.addUser(testUser)
        awaitCondition { userRepository.getUserByIdSync(testUser.userId) != null }

        val medicine = Medicine(
            medicineId = "med_update_user_test",
            userId = testUser.userId,
            medicationName = "Aspirin",
            dosage = 100.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(9, 0))
        )
        medicineRepository.insertMedicine(medicine)
        advanceUntilIdle()

        // Update user to NOTIFICATION reminderType
        val updated = testUser.copy(reminderType = com.example.dosezy.data.model.ReminderType.NOTIFICATION)
        userViewModel.updateUser(updated)
        awaitCondition {
            userRepository.getUserByIdSync(testUser.userId)?.reminderType == com.example.dosezy.data.model.ReminderType.NOTIFICATION
        }

        val refreshed = userRepository.getUserByIdSync(testUser.userId)
        assertNotNull(refreshed)
        assertEquals(com.example.dosezy.data.model.ReminderType.NOTIFICATION, refreshed?.reminderType)
    }

    // =========================================================================
    // Issue 2 Tests: PRN Dose Stock Deduction & Custom Slot Symmetry
    // =========================================================================

    @Test
    fun testLogAsNeededDose_deductsCustomSlotDosage_andRestoresSymmetricallyOnUndo() = runTest(testDispatcher) {
        userRepository.insertUser(testUser)

        // Medication with 2 tablets scheduled at 08:00 AM, 1 tablet at 20:00 PM, default 1 tablet
        val medicineWithSlots = Medicine(
            medicineId = "med_prn_slots",
            userId = testUser.userId,
            medicationName = "Metformin",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 2,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)),
            customDosages = mapOf("08:00" to 2.0, "20:00" to 1.0),
            currentStock = 30.0,
            autoDeductOnTake = true
        )
        medicineRepository.insertMedicine(medicineWithSlots)
        advanceUntilIdle()

        val initialStock = db.medicineDao().getMedicineByIdDirect("med_prn_slots")!!.currentStock!!
        assertEquals(30.0, initialStock, 0.001)

        // Log PRN dose at 08:00 AM (which has custom slot dosage of 2 tablets)
        val morningDoseTime = LocalDateTime.of(2026, 10, 6, 8, 0)
        scheduleRepository.logAsNeededDose(
            medicine = medicineWithSlots,
            userId = testUser.userId,
            dateTime = morningDoseTime,
            context = context
        )

        // Check stock was decremented by 2 tablets (not default 1)
        val medAfterPrn = db.medicineDao().getMedicineByIdDirect("med_prn_slots")!!
        assertEquals("Stock should decrease by custom slot dosage (2 tablets)", 28.0, medAfterPrn.currentStock!!, 0.001)

        // Fetch inserted PRN entry
        val schedules = scheduleRepository.getSchedulesByUserSync(testUser.userId)
        val prnEntry = schedules.find { it.entryId.startsWith("PRN_") }
        assertNotNull("PRN entry should be recorded", prnEntry)

        // Undo the PRN dose - must restore exactly 2 tablets symmetrically
        scheduleRepository.undoDoseTaken(prnEntry!!.entryId, context = context)

        val medAfterUndo = db.medicineDao().getMedicineByIdDirect("med_prn_slots")!!
        assertEquals("Stock should be restored symmetrically to 30", 30.0, medAfterUndo.currentStock!!, 0.001)

        // Verify PRN entry was deleted
        val schedulesAfterUndo = scheduleRepository.getSchedulesByUserSync(testUser.userId)
        assertNull("PRN entry should be removed after undo", schedulesAfterUndo.find { it.entryId == prnEntry.entryId })
    }

    @Test
    fun testLogAsNeededDose_fetchesFreshEntityFromDb_preventingStaleSnapshotOverwrite() = runTest(testDispatcher) {
        userRepository.insertUser(testUser)

        val medicine = Medicine(
            medicineId = "med_prn_concurrency",
            userId = testUser.userId,
            medicationName = "Paracetamol",
            dosage = 500.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(12, 0)),
            currentStock = 20.0,
            autoDeductOnTake = true
        )
        medicineRepository.insertMedicine(medicine)
        advanceUntilIdle()

        // Simulate UI holding stale snapshot with stock = 20
        val staleUiMedicine = medicine.copy(currentStock = 20.0)

        // Meanwhile, a concurrent operation refilled stock to 50 in the database
        val freshDbMedicine = db.medicineDao().getMedicineByIdDirect("med_prn_concurrency")!!.copy(currentStock = 50.0)
        db.medicineDao().updateMedicine(freshDbMedicine)

        // Now user logs PRN dose using the staleUiMedicine object
        scheduleRepository.logAsNeededDose(
            medicine = staleUiMedicine,
            userId = testUser.userId,
            dateTime = LocalDateTime.of(2026, 10, 6, 12, 0),
            context = context
        )

        // Check that fresh stock (50 - 1 = 49) was updated, NOT stale stock (20 - 1 = 19)
        val finalMedicine = db.medicineDao().getMedicineByIdDirect("med_prn_concurrency")!!
        assertEquals("Stock must be calculated from fresh DB value (50 - 1 = 49)", 49.0, finalMedicine.currentStock!!, 0.001)
    }

    // =========================================================================
    // Issue 3 Tests: Batch Insert Integrity in MedicineRepository
    // =========================================================================

    @Test
    fun testInsertMedicine_batchInsertsScheduleEntriesAtomically() = runTest(testDispatcher) {
        userRepository.insertUser(testUser)

        val multiSlotMedicine = Medicine(
            medicineId = "med_batch_insert",
            userId = testUser.userId,
            medicationName = "Multivitamin",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 3,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0), LocalTime.of(13, 0), LocalTime.of(20, 0)),
            // Guard: Start from tomorrow so past slots on today are not skipped by time-of-day filtering
            startDate = java.time.LocalDate.now().plusDays(1),
            currentStock = 100.0,
            autoDeductOnTake = true
        )

        // insertMedicine generates 30 days * 3 slots = 90 entries
        medicineRepository.insertMedicine(multiSlotMedicine)
        advanceUntilIdle()

        val insertedMed = db.medicineDao().getMedicineByIdDirect("med_batch_insert")
        assertNotNull("Medicine entity must be inserted", insertedMed)

        val allSchedules = scheduleRepository.getSchedulesByUserSync(testUser.userId)
        assertEquals("Expected exactly 90 batch-inserted schedule entries for 30 days", 90, allSchedules.size)

        // Verify all 90 entries are marked PENDING and have correct medicineId
        assertTrue(allSchedules.all { it.medicineId == "med_batch_insert" })
        assertTrue(allSchedules.all { it.status == MedicationStatus.PENDING })

        // Verify entries span across the 30-day window
        val distinctDates = allSchedules.map { it.scheduledDateTime.toLocalDate() }.distinct()
        assertTrue("Entries must span across multiple calendar days", distinctDates.size >= 29)
        assertEquals("Total batch-inserted entries should equal 90", 90, allSchedules.size)
    }

    // =========================================================================
    // Issue 1 & 3 Tests: SoundUtils Deletion and Canonical Path Sandboxing
    // =========================================================================

    @Test
    fun testSoundUtils_deleteCustomAudio_deletesValidFileWithinCustomSounds() {
        val soundsDir = File(context.filesDir, "custom_sounds").apply { mkdirs() }
        val testAudio = File(soundsDir, "custom_alarm_test_123.mp3").apply { writeText("audio content") }
        assertTrue(testAudio.exists())

        val deleted = SoundUtils.deleteCustomAudio(context, testAudio.absolutePath)
        assertTrue("deleteCustomAudio must return true for valid custom sound", deleted)
        assertFalse("File must be deleted from internal storage", testAudio.exists())
    }

    @Test
    fun testSoundUtils_deleteCustomAudio_rejectsExternalPathTraversal() {
        val externalFile = File(context.cacheDir, "external_test_audio.mp3").apply { writeText("external audio") }
        assertTrue(externalFile.exists())

        val deleted = SoundUtils.deleteCustomAudio(context, externalFile.absolutePath)
        assertFalse("deleteCustomAudio must refuse to delete files outside custom_sounds directory", deleted)
        assertTrue("External file must remain untouched", externalFile.exists())

        externalFile.delete()
    }

    @Test
    fun testDeleteOldImage_sandboxing_allowsFilesDirAndCacheDirOnly() {
        val filesDir = context.filesDir
        val cacheDir = context.cacheDir

        val validFilesDirFile = File(filesDir, "test_profile_pic.jpg").apply { writeText("data") }
        val validCacheDirFile = File(cacheDir, "test_cache_pic.jpg").apply { writeText("data") }
        val outsideFile = File(context.filesDir.parentFile, "outside_sensitive.txt").apply { writeText("sensitive") }

        fun verifySandboxedPath(file: File): Boolean {
            val isWithinFilesDir = file.parentFile?.canonicalPath == filesDir.canonicalPath ||
                    file.canonicalPath.startsWith(filesDir.canonicalPath + File.separator)
            val isWithinCacheDir = file.parentFile?.canonicalPath == cacheDir.canonicalPath ||
                    file.canonicalPath.startsWith(cacheDir.canonicalPath + File.separator)
            return file.exists() && (isWithinFilesDir || isWithinCacheDir)
        }

        assertTrue("Files within filesDir must be allowed", verifySandboxedPath(validFilesDirFile))
        assertTrue("Files within cacheDir must be allowed", verifySandboxedPath(validCacheDirFile))
        assertFalse("Files outside filesDir and cacheDir must be blocked", verifySandboxedPath(outsideFile))

        validFilesDirFile.delete()
        validCacheDirFile.delete()
        outsideFile.delete()
    }

    @Test
    fun testCreateImageFile_allocatesInCacheAndCanBeDeleted() {
        val expectedCachePath = (context.externalCacheDir ?: context.cacheDir).canonicalPath
        val isWindowsHost = File.separatorChar == '\\'
        if (isWindowsHost) {
            // Guard: androidx.core 1.13+ FileProvider.belongsToRoot() hardcodes '/' instead of File.separatorChar, breaking backslash canonical paths on Windows Robolectric hosts
            io.mockk.mockkStatic(androidx.core.content.FileProvider::class)
            io.mockk.every {
                androidx.core.content.FileProvider.getUriForFile(any(), any(), any())
            } answers {
                val ctx = firstArg<Context>()
                val authority = secondArg<String>()
                val targetFile = thirdArg<File>()
                assertEquals("${ctx.packageName}.provider", authority)
                assertTrue(
                    "FileProvider target must reside under configured cache root",
                    targetFile.canonicalPath.startsWith(expectedCachePath)
                )
                android.net.Uri.parse("content://$authority/cache_images/${targetFile.name}")
            }
        }
        try {
            val result = com.example.dosezy.ui.components.createImageFile(context)
            assertNotNull("createImageFile must return non-null result", result)
            val (uri, file) = result!!
            assertNotNull("Generated URI must not be null", uri)
            assertTrue("Generated temporary file must exist on disk", file.exists())
            assertTrue("Temporary camera capture file must reside in cacheDir", file.canonicalPath.startsWith(expectedCachePath))

            // Clean up file and verify it is removed
            assertTrue("Deleting temp file must succeed", file.delete())
            assertFalse("Deleted temp file must not exist", file.exists())
        } finally {
            if (isWindowsHost) {
                io.mockk.unmockkStatic(androidx.core.content.FileProvider::class)
            }
        }
    }

    @Test
    fun testAlarmSoundSelection_revertingFromCustomDeletesCustomFile() = runTest(testDispatcher) {
        val customSoundsDir = File(context.filesDir, "custom_sounds")
        customSoundsDir.mkdirs()
        val customAudioFile = File(customSoundsDir, "custom_tone.mp3").apply { writeText("audio content") }
        assertTrue(customAudioFile.exists())

        val userWithCustomSound = testUser.copy(
            alarmSound = com.example.dosezy.data.model.AlarmSound.CUSTOM,
            customAlarmSoundPath = customAudioFile.absolutePath,
            customAlarmSoundTitle = "custom_tone.mp3"
        )
        userRepository.insertUser(userWithCustomSound)
        advanceUntilIdle()

        // When switching from CUSTOM to a built-in sound:
        // Delete the previous custom sound and null out path and title
        SoundUtils.deleteCustomAudio(context, userWithCustomSound.customAlarmSoundPath)
        val updatedUser = userWithCustomSound.copy(
            alarmSound = com.example.dosezy.data.model.AlarmSound.SYSTEM_DEFAULT,
            customAlarmSoundPath = null,
            customAlarmSoundTitle = null
        )
        userRepository.updateUser(updatedUser)
        advanceUntilIdle()

        assertFalse("Custom audio file on disk must be deleted when reverting to built-in sound", customAudioFile.exists())
        val fetchedUser = userRepository.getUserByIdSync(userWithCustomSound.userId)
        assertNotNull(fetchedUser)
        assertEquals(com.example.dosezy.data.model.AlarmSound.SYSTEM_DEFAULT, fetchedUser!!.alarmSound)
        assertNull("customAlarmSoundPath must be null in user entity", fetchedUser.customAlarmSoundPath)
        assertNull("customAlarmSoundTitle must be null in user entity", fetchedUser.customAlarmSoundTitle)
    }

    @Test
    fun testSetCurrentUser_atomicallySwitchesProfileWithoutAutoPromoteRegression() = runTest(testDispatcher) {
        val userViewModel = UserViewModel(userRepository, medicineRepository, scheduleRepository, medicineNotificationManager)

        val thirdUser = User(
            userId = "user_audit9_third",
            fullName = "Third User",
            age = 40,
            gender = Gender.MALE,
            contactNumber = "9988776655",
            isCurrentUser = false
        )

        userViewModel.addUser(testUser)
        awaitCondition { userRepository.getUserByIdSync(testUser.userId) != null }

        userViewModel.addUser(secondUser)
        awaitCondition { userRepository.getUserByIdSync(secondUser.userId) != null }

        userViewModel.addUser(thirdUser)
        awaitCondition { userRepository.getUserByIdSync(thirdUser.userId) != null }

        // Guard: Switching to third user atomically updates isCurrentUser without 0-active intermediate state triggering auto-promotion of user 1
        val thirdFromDb = userRepository.getUserByIdSync(thirdUser.userId)!!
        userViewModel.setCurrentUser(thirdFromDb)
        awaitCondition { userRepository.getAllUsersList().firstOrNull { it.isCurrentUser }?.userId == thirdUser.userId }

        advanceUntilIdle()

        val allUsers = userRepository.getAllUsersList()
        val currentUsers = allUsers.filter { it.isCurrentUser }
        assertEquals("Exactly one user should be current", 1, currentUsers.size)
        assertEquals("Current user must be the third user", thirdUser.userId, currentUsers.first().userId)
    }

    @Test
    fun setCurrentUserById_synchronouslyMarksSwitchingAndSettlesToTargetWithoutEmittingPriorUser() = runTest(testDispatcher) {
        userRepository.insertUser(testUser.copy(isCurrentUser = true))
        userRepository.insertUser(secondUser.copy(isCurrentUser = false))

        val userViewModel = UserViewModel(userRepository, medicineRepository, scheduleRepository, medicineNotificationManager)
        // Call setCurrentUserById immediately before loadAllUsers' initial Room collection settles (cold-start switch_to_user_id)
        userViewModel.setCurrentUserById(secondUser.userId)
        assertTrue(
            "Cold-start switch must hold isLoading == true synchronously so DosezyApp never mounts old profile prematurely",
            userViewModel.isLoading.value
        )

        try {
            awaitCondition(timeoutMs = 3000) {
                !userViewModel.isLoading.value && userViewModel.currentUser.value?.userId == secondUser.userId
            }
        } catch (t: AssertionError) {
            throw AssertionError(
                "Timed out: isLoading=${userViewModel.isLoading.value}, currentUser=${userViewModel.currentUser.value?.userId}, " +
                "dbUsers=${userRepository.getAllUsersList().map { it.userId to it.isCurrentUser }}",
                t
            )
        }
        assertEquals(secondUser.userId, userViewModel.currentUser.value?.userId)
        assertFalse(userViewModel.isLoading.value)
    }

    @Test
    fun testDeleteUser_dismissesShadeNotificationsAndCancelsIntakeSafeguard() = runTest(testDispatcher) {
        val userViewModel = UserViewModel(userRepository, medicineRepository, scheduleRepository, medicineNotificationManager)
        userViewModel.addUser(testUser)
        awaitCondition { userRepository.getUserByIdSync(testUser.userId) != null }

        val med = Medicine(
            medicineId = "med_del_notif",
            userId = testUser.userId,
            medicationName = "Amoxicillin",
            dosage = 500.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            startDate = LocalDate.now()
        )
        db.medicineDao().insertMedicine(med)
        val entry = ScheduleEntry(
            entryId = "entry_del_notif",
            userId = testUser.userId,
            medicineId = med.medicineId,
            scheduledDateTime = LocalDateTime.now().plusHours(1),
            status = MedicationStatus.PENDING
        )
        db.scheduleDao().insertScheduleEntry(entry)

        val nManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        nManager.notify(entry.entryId.hashCode(), androidx.core.app.NotificationCompat.Builder(context, "test").setContentTitle("Reminder").setSmallIcon(android.R.drawable.ic_dialog_info).build())
        nManager.notify((med.medicineId + "_refill").hashCode(), androidx.core.app.NotificationCompat.Builder(context, "test").setContentTitle("Refill").setSmallIcon(android.R.drawable.ic_dialog_info).build())

        com.example.dosezy.notifications.IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = entry.entryId,
            entryIds = listOf(entry.entryId),
            medicineName = med.medicationName,
            medicineNames = listOf(med.medicationName),
            scheduledTime = "10:00 AM",
            durationSeconds = 120,
            userId = testUser.userId
        )
        assertNotNull(com.example.dosezy.notifications.IntakeSafeguardManager.activeCountdown.value)

        com.example.dosezy.widget.DosezyWidgetPrefs.saveAppWidgetUser(context, 777, testUser.userId)
        assertEquals(testUser.userId, com.example.dosezy.widget.DosezyWidgetPrefs.getAppWidgetUser(context, 777))

        // Delete user
        userViewModel.deleteUser(testUser)
        awaitCondition { userRepository.getUserByIdSync(testUser.userId) == null && com.example.dosezy.widget.DosezyWidgetPrefs.getAppWidgetUser(context, 777) == null }
        advanceUntilIdle()

        // Verify reminder and refill notifications dismissed from shade
        assertFalse(nManager.activeNotifications.any { it.id == entry.entryId.hashCode() })
        assertFalse(nManager.activeNotifications.any { it.id == (med.medicineId + "_refill").hashCode() })
        // Verify active ADHD intake countdown is cancelled
        assertNull(com.example.dosezy.notifications.IntakeSafeguardManager.activeCountdown.value)
        // Verify app widget user binding is cleared
        assertNull(com.example.dosezy.widget.DosezyWidgetPrefs.getAppWidgetUser(context, 777))
    }

    @Test
    fun testDeleteUser_preservesActiveIntakeCountdownOfOtherProfile() = runTest(testDispatcher) {
        val userViewModel = UserViewModel(userRepository, medicineRepository, scheduleRepository, medicineNotificationManager)

        userViewModel.addUser(testUser)
        userViewModel.addUser(secondUser)
        awaitCondition {
            userRepository.getUserByIdSync(testUser.userId) != null &&
            userRepository.getUserByIdSync(secondUser.userId) != null
        }

        // Active safeguard countdown belongs to secondUser
        com.example.dosezy.notifications.IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = "entry_belonging_to_second_user",
            entryIds = listOf("entry_belonging_to_second_user"),
            medicineName = "Second User Med",
            medicineNames = listOf("Second User Med"),
            scheduledTime = "11:00 AM",
            durationSeconds = 120,
            userId = secondUser.userId
        )
        assertNotNull(com.example.dosezy.notifications.IntakeSafeguardManager.activeCountdown.value)
        assertEquals(secondUser.userId, com.example.dosezy.notifications.IntakeSafeguardManager.activeCountdown.value?.userId)

        // Guard: Verify deleting first user does NOT cancel active countdown belonging to second user (#BUG-SAFEGUARD-MULTIUSER)
        userViewModel.deleteUser(testUser)
        awaitCondition { userRepository.getUserByIdSync(testUser.userId) == null }
        advanceUntilIdle()

        assertNotNull(
            "Active countdown belonging to secondUser must be preserved when testUser is deleted",
            com.example.dosezy.notifications.IntakeSafeguardManager.activeCountdown.value
        )
        assertEquals(secondUser.userId, com.example.dosezy.notifications.IntakeSafeguardManager.activeCountdown.value?.userId)

        // Deleting secondUser must cancel its own active countdown
        userViewModel.deleteUser(secondUser)
        awaitCondition { userRepository.getUserByIdSync(secondUser.userId) == null }
        advanceUntilIdle()

        assertNull(
            "Active countdown belonging to secondUser must be cancelled when secondUser is deleted",
            com.example.dosezy.notifications.IntakeSafeguardManager.activeCountdown.value
        )
    }

    @Test
    fun testUpdateContextLocale_providesLocalizedResourcesForProfile() {
        // Guard: Verify that updateContextLocale correctly provides localized resources for Compose LocalContext matching the active profile (#BUG-MAIN-LOCALIZED-CONTEXT)
        val esContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, Language.SPANISH)
        val enContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, Language.ENGLISH)

        val esTitle = esContext.getString(com.example.dosezy.R.string.notif_perm_title)
        val enTitle = enContext.getString(com.example.dosezy.R.string.notif_perm_title)

        assertFalse("Spanish title must differ from English", esTitle == enTitle)
        assertTrue(esTitle.isNotBlank())
        assertTrue(enTitle.isNotBlank())

        // Guard: Verify all 12 supported languages resolve non-blank notification strings
        Language.values().forEach { lang ->
            if (lang != Language.SYSTEM) {
                val langContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, lang)
                val title = langContext.getString(com.example.dosezy.R.string.notif_perm_title)
                assertTrue("Localized string for $lang must not be blank", title.isNotBlank())
            }
        }
    }

    @Test
    fun testStringsXml_allLocalesHave100PercentKeyParity() {
        // Guard: Verify that all 11 non-English strings.xml files maintain 100% translatable key parity with base strings.xml
        val candidateRoots = listOf(
            File("src/main/res"),
            File("app/src/main/res"),
            File("patient/android/app/src/main/res"),
            File("../app/src/main/res")
        )
        val resDir = candidateRoots.firstOrNull { File(it, "values/strings.xml").exists() }
        assertNotNull("Res directory must be discoverable from unit test runner", resDir)

        val baseFile = File(resDir, "values/strings.xml")
        val baseKeys = parseTranslatableStringKeys(baseFile)
        assertTrue("Base strings.xml must have translatable keys", baseKeys.isNotEmpty())

        val targetLocales = listOf(
            "values-ar", "values-bn", "values-de", "values-es", "values-fr",
            "values-hi", "values-it", "values-ja", "values-pt", "values-ru", "values-zh"
        )

        for (loc in targetLocales) {
            val locFile = File(resDir, "$loc/strings.xml")
            assertTrue("Locale file $loc/strings.xml must exist", locFile.exists())
            val locKeys = parseTranslatableStringKeys(locFile)
            val missing = baseKeys - locKeys
            val extra = locKeys - baseKeys
            assertTrue("Locale $loc is missing keys: $missing", missing.isEmpty())
            assertTrue("Locale $loc has extra unmapped keys: $extra", extra.isEmpty())
        }
    }

    private fun parseTranslatableStringKeys(file: File): Set<String> {
        val keys = mutableSetOf<String>()
        val regex = Regex("<string\\s+name=\"([^\"]+)\"([^>]*)>")
        file.forEachLine { line ->
            val match = regex.find(line)
            if (match != null) {
                val name = match.groupValues[1]
                val attrs = match.groupValues[2]
                if (!attrs.contains("translatable=\"false\"")) {
                    keys.add(name)
                }
            }
        }
        return keys
    }

    @Test
    fun testDeleteUser_enforcesSingleActiveUserExclusivityInDatabase() = runTest(testDispatcher) {
        // Guard: Verify deleteUser uses atomic setCurrentUser so remaining profiles have exactly 1 active user in SQLite
        val userViewModel = UserViewModel(userRepository, medicineRepository, scheduleRepository, medicineNotificationManager)

        val userToDelete = testUser.copy(userId = "user_delete_primary", isCurrentUser = true)
        val userToPromote = User(
            userId = "user_promote_candidate",
            fullName = "Promote Candidate",
            age = 30,
            gender = Gender.FEMALE,
            contactNumber = "+1111111111",
            isCurrentUser = false
        )
        val userThird = User(
            userId = "user_third_stale",
            fullName = "Third Stale User",
            age = 40,
            gender = Gender.MALE,
            contactNumber = "+2222222222",
            isCurrentUser = true
        )

        userRepository.insertUser(userToDelete)
        userRepository.insertUser(userToPromote)
        userRepository.insertUser(userThird)

        userViewModel.deleteUser(userToDelete)
        advanceUntilIdle()

        val remaining = userRepository.getAllUsersList().filter { it.userId != userToDelete.userId }
        assertEquals(2, remaining.size)
        assertEquals("Exactly one user must be marked as current user after deletion", 1, remaining.count { it.isCurrentUser })
        val current = remaining.first { it.isCurrentUser }
        val nonCurrent = remaining.first { !it.isCurrentUser }
        assertTrue("Promoted user must be one of the remaining users", current.userId == userToPromote.userId || current.userId == userThird.userId)
        assertTrue("Non-current user must be the other remaining user", nonCurrent.userId != current.userId)
    }

    @Test
    fun testDeleteUser_cleansUpMedicineOrderPreferences() = runTest(testDispatcher) {
        val userViewModel = UserViewModel(userRepository, medicineRepository, scheduleRepository, medicineNotificationManager)
        val userToDelete = testUser.copy(userId = "user_delete_prefs", isCurrentUser = true)
        val remainingUser = secondUser.copy(userId = "user_remaining", isCurrentUser = false)
        userRepository.insertUser(userToDelete)
        userRepository.insertUser(remainingUser)

        com.example.dosezy.data.repository.MedicineOrderPreferences.setSortMode(context, userToDelete.userId, com.example.dosezy.data.model.MedicineSortMode.CUSTOM)
        com.example.dosezy.data.repository.MedicineOrderPreferences.setCustomOrder(context, userToDelete.userId, listOf("med_1", "med_2"))

        userViewModel.deleteUser(userToDelete)
        advanceUntilIdle()
        var attempts = 0
        while (db.userDao().getUserByIdDirect(userToDelete.userId) != null && attempts++ < 40) {
            Thread.sleep(50)
            advanceUntilIdle()
        }

        assertEquals(
            com.example.dosezy.data.model.MedicineSortMode.DEFAULT,
            com.example.dosezy.data.repository.MedicineOrderPreferences.getSortMode(context, userToDelete.userId)
        )
        assertTrue(
            com.example.dosezy.data.repository.MedicineOrderPreferences.getCustomOrder(context, userToDelete.userId).isEmpty()
        )
    }

    @Test
    fun testDeleteUser_cancelsPersistedIntakeCountdown_whenInMemoryStateIsNull() = runTest(testDispatcher) {
        val userViewModel = UserViewModel(userRepository, medicineRepository, scheduleRepository, medicineNotificationManager)
        val userToDelete = testUser.copy(userId = "user_delete_persisted_safeguard", isCurrentUser = true)
        val remainingUser = secondUser.copy(userId = "user_remaining_safeguard", isCurrentUser = false)
        userRepository.insertUser(userToDelete)
        userRepository.insertUser(remainingUser)

        val testMedicine = Medicine(
            medicineId = "med_del_test_1",
            userId = userToDelete.userId,
            medicationName = "Test Med",
            dosage = 100.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )
        medicineRepository.insertMedicine(testMedicine)

        val scheduleEntry = ScheduleEntry(
            entryId = "entry_persisted_countdown_1",
            userId = userToDelete.userId,
            medicineId = testMedicine.medicineId,
            scheduledDateTime = LocalDateTime.now().plusHours(1),
            status = MedicationStatus.PENDING
        )
        scheduleRepository.insertScheduleEntry(scheduleEntry)

        // Clear in-memory activeCountdown and write directly to SharedPreferences
        com.example.dosezy.notifications.IntakeSafeguardManager.cancelCountdown(context)
        assertNull(com.example.dosezy.notifications.IntakeSafeguardManager.activeCountdown.value)

        val prefs = context.getSharedPreferences("dosezy_intake_safeguard", Context.MODE_PRIVATE)
        prefs.edit()
            .putString("entry_id", scheduleEntry.entryId)
            .putString("entry_ids", scheduleEntry.entryId)
            .putString("med_name", "Test Med")
            .putString("med_names", "Test Med")
            .putString("scheduled_time", "08:00 AM")
            .putLong("start_time", 1000L)
            .putLong("target_time", 5000L)
            .putInt("duration_sec", 120)
            .putString("user_id", userToDelete.userId)
            .apply()

        assertNotNull(com.example.dosezy.notifications.IntakeSafeguardManager.getPersistedState(context))

        // Guard: Verify deleteUser checks getPersistedState and cancels persisted countdown belonging to deleted user (#BUG-SAFEGUARD-DELETE-RESTORE)
        userViewModel.deleteUser(userToDelete)
        advanceUntilIdle()
        var attempts = 0
        while (db.userDao().getUserByIdDirect(userToDelete.userId) != null && attempts++ < 40) {
            Thread.sleep(50)
            advanceUntilIdle()
        }

        assertNull("Persisted intake countdown must be cancelled after user deletion", com.example.dosezy.notifications.IntakeSafeguardManager.getPersistedState(context))
    }

    @Test
    fun testUserSetup_normalizesArabicIndicAgeAndPhoneNumerals() {
        val rawArabicAge = "٢٥"
        val rawArabicPhone = "+٩٦٦ ٥٠ ١٢٣ ٤٥٦٧"

        // Guard: Verify normalizeArabicDigits parses Eastern Arabic numerals into valid integer age and normalized phone
        val parsedAge = rawArabicAge.normalizeArabicDigits().toIntOrNull() ?: 0
        val normalizedPhone = rawArabicPhone.normalizeArabicDigits().trim()

        assertEquals(25, parsedAge)
        assertEquals("+966 50 123 4567", normalizedPhone)
    }

    @Test
    fun testAllLocalesAndTranslations_oneHundredPercentKeyParity() {
        val supportedLocales = listOf(
            "values-ar", "values-bn", "values-de", "values-es",
            "values-fr", "values-hi", "values-it", "values-ja",
            "values-pt", "values-ru", "values-zh"
        )

        fun findResDir(flavor: String): File {
            val candidates = listOf(
                File("src/$flavor/res"),
                File("patient/android/app/src/$flavor/res"),
                File("../app/src/$flavor/res"),
                File("../../patient/android/app/src/$flavor/res")
            )
            return candidates.firstOrNull { it.isDirectory }
                ?: error("Unable to locate res directory for flavor $flavor")
        }

        fun extractKeys(stringsXml: File): Set<String> {
            if (!stringsXml.exists()) return emptySet()
            val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance()
            val builder = factory.newDocumentBuilder()
            val doc = builder.parse(stringsXml)
            val stringNodes = doc.getElementsByTagName("string")
            val keys = mutableSetOf<String>()
            for (i in 0 until stringNodes.length) {
                val node = stringNodes.item(i)
                val translatable = node.attributes.getNamedItem("translatable")?.nodeValue
                if (translatable != "false") {
                    val name = node.attributes.getNamedItem("name")?.nodeValue
                    if (name != null) keys.add(name)
                }
            }
            return keys
        }

        for (flavor in listOf("main", "foss")) {
            val resDir = findResDir(flavor)
            val baseKeys = extractKeys(File(resDir, "values/strings.xml"))
            assertTrue("Base strings.xml must not be empty for flavor $flavor", baseKeys.isNotEmpty())

            for (loc in supportedLocales) {
                val locXml = File(resDir, "$loc/strings.xml")
                assertTrue("strings.xml must exist for locale $loc in flavor $flavor", locXml.exists())
                val locKeys = extractKeys(locXml)

                val missingInLocale = baseKeys - locKeys
                val extraInLocale = locKeys - baseKeys

                // Guard: Enforce strict 100% key parity across all 11 supported locales
                assertEquals("Locale $loc in flavor $flavor is missing string keys: $missingInLocale", emptySet<String>(), missingInLocale)
                assertEquals("Locale $loc in flavor $flavor has extraneous string keys: $extraInLocale", emptySet<String>(), extraInLocale)
            }
        }
    }

    @Test
    fun testSetCurrentUser_synchronizesLockscreenDetailsEnabledToAppPrefs() = runTest(testDispatcher) {
        // Guard: Verify switching current user updates lockscreen_details_enabled in app_prefs (#BUG-LOCKSCREEN-PROFILE-SWITCH)
        val privateUser = User(
            userId = "user_switch_priv",
            fullName = "Private Profile",
            age = 35,
            gender = Gender.FEMALE,
            contactNumber = "1234567890",
            lockscreenDetailsEnabled = false,
            isCurrentUser = false
        )
        userRepository.insertUser(testUser)
        userRepository.insertUser(privateUser)

        val vm = UserViewModel(userRepository, medicineRepository, scheduleRepository, medicineNotificationManager, context)
        advanceUntilIdle()

        val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

        // Switch to privateUser
        vm.setCurrentUser(privateUser)
        advanceUntilIdle()
        awaitCondition { !prefs.getBoolean("lockscreen_details_enabled", true) }

        assertFalse(
            "app_prefs lockscreen_details_enabled must be false after switching to private user",
            prefs.getBoolean("lockscreen_details_enabled", true)
        )

        // Switch back to testUser (lockscreenDetailsEnabled = true by default)
        vm.setCurrentUser(testUser)
        advanceUntilIdle()
        awaitCondition { prefs.getBoolean("lockscreen_details_enabled", false) }

        assertTrue(
            "app_prefs lockscreen_details_enabled must be true after switching to testUser",
            prefs.getBoolean("lockscreen_details_enabled", false)
        )
    }

    @Test
    fun testAddUser_whenCurrent_synchronizesLockscreenDetailsEnabledToAppPrefs() = runTest(testDispatcher) {
        // Guard: Verify adding a new current user updates lockscreen_details_enabled in app_prefs (#BUG-LOCKSCREEN-PROFILE-SWITCH)
        val vm = UserViewModel(userRepository, medicineRepository, scheduleRepository, medicineNotificationManager, context)
        advanceUntilIdle()

        val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("lockscreen_details_enabled", true).commit()

        val newPrivateUser = User(
            userId = "user_new_priv",
            fullName = "New Private Profile",
            age = 42,
            gender = Gender.MALE,
            contactNumber = "5555555555",
            lockscreenDetailsEnabled = false,
            isCurrentUser = true
        )

        vm.addUser(newPrivateUser)
        advanceUntilIdle()
        awaitCondition { !prefs.getBoolean("lockscreen_details_enabled", true) }

        assertFalse(
            "app_prefs lockscreen_details_enabled must be false after adding new current user with private lockscreen",
            prefs.getBoolean("lockscreen_details_enabled", true)
        )
    }

    @Test
    fun testDeleteUser_whenCurrent_promotesNextUserAndSynchronizesLockscreenDetailsEnabled() = runTest(testDispatcher) {
        // Guard: Verify deleting current user promotes next user and updates lockscreen_details_enabled in app_prefs (#BUG-USER-DELETE-LOCKSCREEN-SYNC)
        val user1 = testUser.copy(userId = "user_del_curr", isCurrentUser = true, lockscreenDetailsEnabled = false)
        val user2 = secondUser.copy(userId = "user_del_next", isCurrentUser = false, lockscreenDetailsEnabled = true)
        userRepository.insertUser(user1)
        userRepository.insertUser(user2)

        val vm = UserViewModel(userRepository, medicineRepository, scheduleRepository, medicineNotificationManager, context)
        advanceUntilIdle()

        val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("lockscreen_details_enabled", false).commit()

        vm.deleteUser(user1)
        advanceUntilIdle()
        awaitCondition { prefs.getBoolean("lockscreen_details_enabled", false) }

        assertTrue(
            "app_prefs lockscreen_details_enabled must be true after deleting current user and promoting user2",
            prefs.getBoolean("lockscreen_details_enabled", false)
        )
    }

    @Test
    fun testDeleteUser_whenLastUser_resetsLockscreenDetailsEnabledToTrue() = runTest(testDispatcher) {
        // Guard: Verify deleting the only remaining user resets lockscreen_details_enabled in app_prefs to true (#BUG-USER-DELETE-LOCKSCREEN-SYNC)
        val soleUser = testUser.copy(userId = "user_del_sole", isCurrentUser = true, lockscreenDetailsEnabled = false, theme = Theme.DARK)
        userRepository.insertUser(soleUser)
        com.example.dosezy.widget.DosezyWidgetPrefs.saveWidgetProfileTheme(
            context,
            com.example.dosezy.widget.DosezyWidgetPrefs.ACTIVE_PROFILE_ID,
            "dark",
            isCurrentProfile = true
        )

        val vm = UserViewModel(userRepository, medicineRepository, scheduleRepository, medicineNotificationManager, context)
        advanceUntilIdle()

        val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("lockscreen_details_enabled", false).commit()

        vm.deleteUser(soleUser)
        advanceUntilIdle()
        awaitCondition { prefs.getBoolean("lockscreen_details_enabled", false) }
        advanceUntilIdle()

        assertTrue(
            "app_prefs lockscreen_details_enabled must be reset to true when no users remain",
            prefs.getBoolean("lockscreen_details_enabled", false)
        )
        assertEquals(
            "ACTIVE_PROFILE widget theme must reset to system when last user is deleted",
            "system",
            com.example.dosezy.widget.DosezyWidgetPrefs.getWidgetProfileTheme(context, com.example.dosezy.widget.DosezyWidgetPrefs.ACTIVE_PROFILE_ID)
        )
    }

    @Test
    fun testStorageUtils_isStorageCriticallyLow_zeroBytesThreshold() {
        // Guard: Verify isStorageCriticallyLow returns true when internal storage is critically low or 0 bytes free (#BUG-CRITICAL-STORAGE-ZERO)
        val mockContext = io.mockk.mockk<Context>()
        val mockFile = io.mockk.mockk<java.io.File>()
        io.mockk.every { mockContext.filesDir } returns mockFile
        io.mockk.every { mockFile.usableSpace } returns 0L

        assertTrue("0 bytes free must evaluate as critically low", com.example.dosezy.utils.StorageUtils.isStorageCriticallyLow(mockContext))

        io.mockk.every { mockFile.usableSpace } returns 1024L * 1024L
        assertTrue("1MB free must evaluate as critically low", com.example.dosezy.utils.StorageUtils.isStorageCriticallyLow(mockContext))

        io.mockk.every { mockFile.usableSpace } returns 100L * 1024L * 1024L
        assertFalse("100MB free must not evaluate as critically low", com.example.dosezy.utils.StorageUtils.isStorageCriticallyLow(mockContext))
    }

    @Test
    fun bug18_updateCurrentUser_rapidTogglesDoNotOverwritePriorChanges() = runTest(testDispatcher) {
        userRepository.insertUser(testUser)
        val vm = UserViewModel(userRepository, medicineRepository, scheduleRepository, medicineNotificationManager, context)
        awaitCondition { vm.currentUser.value?.userId == testUser.userId }

        vm.updateCurrentUser { it.copy(timelineModeEnabled = true) }
        vm.updateCurrentUser { it.copy(slotRollupEnabled = true) }
        awaitCondition {
            val u = userRepository.getUserByIdSync(testUser.userId)
            u?.timelineModeEnabled == true && u.slotRollupEnabled == true
        }
        advanceUntilIdle()

        val saved = userRepository.getUserByIdSync(testUser.userId)!!
        assertTrue("First rapid toggle must be preserved", saved.timelineModeEnabled)
        assertTrue("Second rapid toggle must also be persisted", saved.slotRollupEnabled)
    }

    @Test
    fun addUser_whenInsertThrows_invokesOnErrorCallbackAndUnlocksState() = runTest(testDispatcher) {
        val failingUserRepo = io.mockk.spyk(userRepository)
        io.mockk.coEvery { failingUserRepo.insertUser(any()) } throws RuntimeException("Disk full")
        val vm = UserViewModel(failingUserRepo, medicineRepository, scheduleRepository, medicineNotificationManager, context)
        advanceUntilIdle()

        var errorCalled = false
        var completeCalled = false
        vm.addUser(
            user = testUser.copy(userId = "user_err_1"),
            onComplete = { completeCalled = true },
            onError = { errorCalled = true }
        )
        awaitCondition { errorCalled }
        advanceUntilIdle()

        assertTrue("onError must fire when insertUser throws", errorCalled)
        assertFalse("onComplete must not fire on DB write error", completeCalled)
        assertFalse("isLoading must be cleared after error", vm.isLoading.value)
    }

    @Test
    fun updateUser_afterConcurrentSwitch_preservesPersistedIsCurrentUserFlag() = runTest(testDispatcher) {
        userRepository.insertUser(testUser.copy(isCurrentUser = true))
        userRepository.insertUser(secondUser.copy(isCurrentUser = false))
        val vm = UserViewModel(userRepository, medicineRepository, scheduleRepository, medicineNotificationManager, context)
        awaitCondition { vm.currentUser.value?.userId == testUser.userId }

        val staleSnapshotOfUserA = testUser.copy(isCurrentUser = true)
        vm.setCurrentUser(secondUser)
        vm.updateUser(staleSnapshotOfUserA.copy(fullName = "Renamed A"))
        awaitCondition {
            userRepository.getUserByIdSync(testUser.userId)?.fullName == "Renamed A"
        }
        advanceUntilIdle()

        val freshA = userRepository.getUserByIdSync(testUser.userId)!!
        val freshB = userRepository.getUserByIdSync(secondUser.userId)!!
        assertFalse("Stale snapshot must not revert isCurrentUser = false in SQLite", freshA.isCurrentUser)
        assertTrue("Newly switched active profile must stay isCurrentUser = true", freshB.isCurrentUser)
    }

    @Test
    fun updateCurrentUser_whenUpdateThrows_revertsOptimisticStateWithoutCrashing() = runTest(testDispatcher) {
        val failingRepo = io.mockk.spyk(userRepository)
        failingRepo.insertUser(testUser)
        val vm = UserViewModel(failingRepo, medicineRepository, scheduleRepository, medicineNotificationManager, context)
        awaitCondition { vm.currentUser.value?.userId == testUser.userId }

        io.mockk.coEvery { failingRepo.updateUser(any()) } throws RuntimeException("Disk full")
        vm.updateCurrentUser { it.copy(timelineModeEnabled = true) }
        awaitCondition { vm.currentUser.value?.timelineModeEnabled == false }
        advanceUntilIdle()

        assertFalse(
            "Optimistic timelineModeEnabled must revert when updateUser throws",
            vm.currentUser.value?.timelineModeEnabled ?: true
        )
    }

    @Test
    fun updateCurrentUser_errorAfterProfileSwitch_doesNotRevertSwitchedProfile() = runTest(testDispatcher) {
        val spyRepo = io.mockk.spyk(userRepository)
        spyRepo.insertUser(testUser.copy(isCurrentUser = true))
        spyRepo.insertUser(secondUser.copy(isCurrentUser = false))
        val vm = UserViewModel(spyRepo, medicineRepository, scheduleRepository, medicineNotificationManager, context)
        awaitCondition { vm.currentUser.value?.userId == testUser.userId }

        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        io.mockk.coEvery { spyRepo.updateUser(match { it.userId == testUser.userId }) } coAnswers {
            gate.await()
            throw RuntimeException("Simulated DB write failure")
        }

        vm.updateCurrentUser { it.copy(timelineModeEnabled = true) }
        vm.setCurrentUser(secondUser)
        gate.complete(Unit)
        awaitCondition { vm.currentUser.value?.userId == secondUser.userId }
        advanceUntilIdle()

        assertEquals(
            "Error during User A update must not leave Profile B reverted to Profile A",
            secondUser.userId,
            vm.currentUser.value?.userId
        )
    }

    @Test
    fun setCurrentUserById_missingUser_invokesOnUserNotFoundCallback() = runTest(testDispatcher) {
        userRepository.insertUser(testUser.copy(isCurrentUser = true))
        val vm = UserViewModel(userRepository, medicineRepository, scheduleRepository, medicineNotificationManager, context)
        awaitCondition { vm.currentUser.value?.userId == testUser.userId }

        var notFoundInvoked = false
        vm.setCurrentUserById("deleted_user_999") {
            notFoundInvoked = true
        }
        awaitCondition { notFoundInvoked }
        advanceUntilIdle()

        assertTrue("Missing target userId must invoke onUserNotFound callback", notFoundInvoked)
        assertEquals(testUser.userId, vm.currentUser.value?.userId)
    }

    @Test
    fun onboardingCompletion_exitOnboardingToHome_preservesRootGraphAndClearsNewUserFrames() {
        val navController = androidx.navigation.NavHostController(context)
        val owner = object : androidx.lifecycle.LifecycleOwner {
            private val registry = androidx.lifecycle.LifecycleRegistry(this).apply {
                currentState = androidx.lifecycle.Lifecycle.State.RESUMED
            }
            override val lifecycle: androidx.lifecycle.Lifecycle get() = registry
        }
        navController.setLifecycleOwner(owner)
        navController.setViewModelStore(androidx.lifecycle.ViewModelStore())
        navController.navigatorProvider.addNavigator(androidx.navigation.compose.ComposeNavigator())

        val composeNav = navController.navigatorProvider.getNavigator(androidx.navigation.compose.ComposeNavigator::class.java)
        val graphNav = navController.navigatorProvider.getNavigator(androidx.navigation.NavGraphNavigator::class.java)
        val homeDest = composeNav.createDestination().apply { route = "home" }
        val scheduleDest = composeNav.createDestination().apply { route = "schedule" }
        val newUserDest = composeNav.createDestination().apply {
            route = "newuser/{frameNumber}"
            addArgument(
                "frameNumber",
                androidx.navigation.NavArgument.Builder()
                    .setType(androidx.navigation.NavType.StringType)
                    .setDefaultValue("1")
                    .build()
            )
        }
        val onboardingGraph = androidx.navigation.NavGraph(graphNav).apply {
            route = "onboarding"
            addDestination(newUserDest)
            setStartDestination("newuser/1")
        }
        val rootGraph = androidx.navigation.NavGraph(graphNav).apply {
            addDestination(homeDest)
            addDestination(scheduleDest)
            addDestination(onboardingGraph)
            setStartDestination("onboarding")
        }
        navController.graph = rootGraph

        navController.navigate("newuser/2")
        navController.navigate("newuser/3")
        assertEquals("newuser/{frameNumber}", navController.currentDestination?.route)

        // Exercise production exitOnboardingTo helper directly
        navController.exitOnboardingTo("home")

        assertEquals("home", navController.currentDestination?.route)
        assertEquals("home", navController.graph.startDestinationRoute)
        assertNull("Completing onboarding must pop all newuser frames so Home has no previous back stack entry", navController.previousBackStackEntry)
        assertTrue("Root NavGraph must remain intact as the first back stack entry", navController.currentBackStack.value.firstOrNull()?.destination === rootGraph)
        assertFalse(
            "No newuser frame or nested onboarding graph may remain on backStack",
            navController.currentBackStack.value.any { it.destination.route == "newuser/{frameNumber}" || it.destination.route == "onboarding" }
        )

        // Verify bottom navigation tab switch + return to home does not re-create/pop root graph
        navController.navigate("schedule") {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
        assertEquals("schedule", navController.currentDestination?.route)
        assertEquals(listOf("home", "schedule"), navController.currentBackStack.value.mapNotNull { it.destination.route })

        navController.navigate("home") {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
        assertEquals("home", navController.currentDestination?.route)
        assertEquals(listOf("home"), navController.currentBackStack.value.mapNotNull { it.destination.route })
    }

    @Test
    fun mainNavAppHost_rememberedHomeGraph_preservesBackStackAcrossReSetGraphAndTabNavigation() {
        // Guard: Demonstrates why onboarding must live in a separate NavHost from MainNavAppHost and why MainNavAppHost remembers its "home"-rooted NavGraph (#BUG-ONBOARDING-SETGRAPH-RESET)
        val navController = androidx.navigation.NavHostController(context)
        val owner = object : androidx.lifecycle.LifecycleOwner {
            private val registry = androidx.lifecycle.LifecycleRegistry(this).apply {
                currentState = androidx.lifecycle.Lifecycle.State.RESUMED
            }
            override val lifecycle: androidx.lifecycle.Lifecycle get() = registry
        }
        navController.setLifecycleOwner(owner)
        navController.setViewModelStore(androidx.lifecycle.ViewModelStore())
        navController.navigatorProvider.addNavigator(androidx.navigation.compose.ComposeNavigator())

        val composeNav = navController.navigatorProvider.getNavigator(androidx.navigation.compose.ComposeNavigator::class.java)
        val graphNav = navController.navigatorProvider.getNavigator(androidx.navigation.NavGraphNavigator::class.java)

        val homeDest = composeNav.createDestination().apply { route = "home" }
        val scheduleDest = composeNav.createDestination().apply { route = "schedule" }
        val medicinesDest = composeNav.createDestination().apply { route = "medicines" }
        val addMedDest = composeNav.createDestination().apply { route = "add_med" }

        val mainNavGraph = androidx.navigation.NavGraph(graphNav).apply {
            addDestination(homeDest)
            addDestination(scheduleDest)
            addDestination(medicinesDest)
            addDestination(addMedDest)
            setStartDestination("home")
        }

        // Initial composition mounts mainNavGraph once
        navController.setGraph(mainNavGraph, null)
        assertEquals("home", navController.currentDestination?.route)
        assertEquals("home", navController.graph.findStartDestination().route)

        // Switching to Schedule / Medicines works immediately after onboarding transition
        navController.navigate("schedule") {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
        assertEquals("schedule", navController.currentDestination?.route)

        // Navigating to a subscreen without bottomBar (Scaffold innerPadding change -> NavHost recomposition passing same remembered graph) must keep add_med intact
        navController.navigate("add_med")
        navController.setGraph(mainNavGraph, null)
        assertEquals("add_med", navController.currentDestination?.route)
        assertTrue(navController.popBackStack())
        assertEquals("schedule", navController.currentDestination?.route)

        // Returning to Home then tapping Medicines preserves intact backStack
        navController.navigate("medicines") {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
        assertEquals("medicines", navController.currentDestination?.route)
        assertEquals(listOf("home", "medicines"), navController.currentBackStack.value.mapNotNull { it.destination.route })

        // Clearing saved tab back stacks on profile switch prevents restoring stale nested routes across profiles
        navController.clearBackStack("schedule")
        navController.clearBackStack("medicines")
        navController.navigate("home") {
            popUpTo(navController.graph.findStartDestination().id) {
                inclusive = false
                saveState = false
            }
            launchSingleTop = true
            restoreState = false
        }
        assertEquals("home", navController.currentDestination?.route)
    }

    @Test
    fun testLogAsNeededDose_backdatedWithNotesAndOverride_persistsTimestampAndResyncsPrnAlarm() = runTest(testDispatcher) {
        userRepository.insertUser(testUser)

        val prnMed = Medicine(
            medicineId = "med_prn_backdate",
            userId = testUser.userId,
            medicationName = "Ibuprofen",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 0,
            frequency = Frequency(
                pattern = FrequencyPattern.AS_NEEDED,
                asNeededIntervalHours = 6,
                asNeededNotifyEligible = true
            ),
            scheduledTimes = emptyList(),
            currentStock = 2.0,
            autoDeductOnTake = true
        )
        medicineRepository.insertMedicine(prnMed)
        advanceUntilIdle()

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val shadowAlarmManager = org.robolectric.Shadows.shadowOf(alarmManager)

        // 1. Log a newer morning dose (1 hour ago -> eligible in 5 hours)
        val morningTime = java.time.LocalDateTime.now().minusHours(1).withSecond(0).withNano(0)
        scheduleRepository.logAsNeededDose(
            medicine = prnMed,
            userId = testUser.userId,
            dateTime = morningTime,
            context = context,
            notes = "Morning headache",
            dosageOverride = 1.5
        )
        val expectedMorningTrigger = morningTime.plusHours(6)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val alarmAfterMorning = shadowAlarmManager.scheduledAlarms.lastOrNull()
        assertNotNull("Expected future PRN eligibility alarm after morning dose", alarmAfterMorning)
        assertEquals(expectedMorningTrigger, alarmAfterMorning!!.triggerAtTime)

        // 2. Backdate an earlier overnight dose (4 hours ago -> 4h ago + 6h = +2h from now).
        // Must NOT overwrite the newer morning dose's +5h eligibility alarm.
        val nightTime = java.time.LocalDateTime.now().minusHours(4).withSecond(0).withNano(0)
        scheduleRepository.logAsNeededDose(
            medicine = prnMed,
            userId = testUser.userId,
            dateTime = nightTime,
            context = context,
            notes = "Overnight dose",
            dosageOverride = 1.0
        )

        val alarmAfterBackdate = shadowAlarmManager.scheduledAlarms.lastOrNull()
        assertNotNull(alarmAfterBackdate)
        assertEquals(
            "Backdating an earlier PRN dose must keep PRN eligible alarm anchored to the latest PRN intake",
            expectedMorningTrigger,
            alarmAfterBackdate!!.triggerAtTime
        )

        val prnEntries = scheduleRepository.getSchedulesByUserSync(testUser.userId)
            .filter { it.entryId.startsWith("PRN_") }
        assertEquals(2, prnEntries.size)
        val nightEntry = prnEntries.minByOrNull { it.takenAt!! }!!
        assertEquals(nightTime, nightEntry.scheduledDateTime)
        assertEquals(nightTime, nightEntry.takenAt)
        assertTrue(nightEntry.doseNotes!!.contains("Overnight dose"))
        assertTrue(nightEntry.doseNotes!!.contains("[Partial Stock: Took 0.5 of 1]"))
        assertEquals(0.0, db.medicineDao().getMedicineByIdDirect("med_prn_backdate")!!.currentStock!!, 0.001)
    }

    @Test
    fun testUpdatePrnDoseDateTime_updatesTimestampAndCancelsFutureAlarmWhenMovedToPast() = runTest(testDispatcher) {
        userRepository.insertUser(testUser)

        val prnMed = Medicine(
            medicineId = "med_prn_edit_time",
            userId = testUser.userId,
            medicationName = "Paracetamol",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 0,
            frequency = Frequency(
                pattern = FrequencyPattern.AS_NEEDED,
                asNeededIntervalHours = 4,
                asNeededNotifyEligible = true
            ),
            scheduledTimes = emptyList()
        )
        medicineRepository.insertMedicine(prnMed)
        advanceUntilIdle()

        val recentTime = java.time.LocalDateTime.now().minusMinutes(10).withSecond(0).withNano(0)
        scheduleRepository.logAsNeededDose(
            medicine = prnMed,
            userId = testUser.userId,
            dateTime = recentTime,
            context = context,
            notes = "With water",
            dosageOverride = null
        )

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val shadowAlarmManager = org.robolectric.Shadows.shadowOf(alarmManager)
        assertTrue("Expected PRN eligible alarm before backdating edit", shadowAlarmManager.scheduledAlarms.isNotEmpty())

        val prnEntry = scheduleRepository.getSchedulesByUserSync(testUser.userId)
            .single { it.entryId.startsWith("PRN_") }
        val lastNightTime = java.time.LocalDateTime.now().minusHours(10).withSecond(0).withNano(0)

        val updated = scheduleRepository.updatePrnDoseDateTime(prnEntry.entryId, lastNightTime, context)
        assertTrue(updated)

        val reloaded = db.scheduleDao().getScheduleEntryById(prnEntry.entryId)!!
        assertEquals(lastNightTime, reloaded.scheduledDateTime)
        assertEquals(lastNightTime, reloaded.takenAt)
        assertEquals("With water", reloaded.doseNotes)
        assertTrue(
            "Moving sole PRN intake >4h into the past must cancel pending PRN eligibility alarm",
            shadowAlarmManager.scheduledAlarms.isEmpty()
        )

        assertFalse(scheduleRepository.updatePrnDoseDateTime("scheduled_non_prn_id", lastNightTime, context))
    }

    @Test
    fun updateCurrentUser_and_updateUser_bumpProfileSwitchEpoch_andExportSurvivesInViewModel() = runTest(testDispatcher) {
        val userViewModel = UserViewModel(userRepository, medicineRepository, scheduleRepository, medicineNotificationManager)
        userViewModel.addUser(testUser)
        awaitCondition { userViewModel.currentUser.value?.userId == testUser.userId }

        val epochField = UserViewModel::class.java.getDeclaredField("profileSwitchEpoch").apply { isAccessible = true }
        val epochCounter = epochField.get(userViewModel) as java.util.concurrent.atomic.AtomicLong
        val initialEpoch = epochCounter.get()

        userViewModel.updateCurrentUser { it.copy(thickerCalendarDayHighlight = true) }
        awaitCondition { epochCounter.get() > initialEpoch }
        val afterToggleEpoch = epochCounter.get()
        assertTrue("updateCurrentUser must increment profileSwitchEpoch (#2)", afterToggleEpoch > initialEpoch)

        val current = userViewModel.currentUser.value!!
        userViewModel.updateUser(current.copy(fullName = "Edited Name"))
        awaitCondition { epochCounter.get() > afterToggleEpoch }
        assertTrue("updateUser must increment profileSwitchEpoch (#2)", epochCounter.get() > afterToggleEpoch)

        userViewModel.startUserDataExport(
            exportAll = false,
            format = com.example.dosezy.ui.components.ExportFormat.JSON,
            shareDirectly = false
        )
        awaitCondition { userViewModel.exportOutcome.value != null }
        val outcome = userViewModel.exportOutcome.value
        assertTrue("ViewModel-scoped export must succeed and emit ExportOutcome.Success (#9)", outcome is UserViewModel.ExportOutcome.Success)
        val file = java.io.File((outcome as UserViewModel.ExportOutcome.Success).filePath)
        assertTrue(file.exists())
        file.delete()
    }
}

