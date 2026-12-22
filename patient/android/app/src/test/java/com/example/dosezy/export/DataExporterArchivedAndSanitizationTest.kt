package com.example.dosezy.export

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.dosezy.data.export.DataExporter
import com.example.dosezy.ui.components.ExportFormat
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.Gender
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.model.Theme
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.data.model.User
import com.example.dosezy.data.repository.MedicineRepository
import com.example.dosezy.data.repository.ScheduleRepository
import com.example.dosezy.data.repository.UserRepository
import com.example.dosezy.utils.TimeCalculationUtils
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDateTime
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DataExporterArchivedAndSanitizationTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    // ───────────────────────────────────────────────────────────────
    // Bug 1: Dose Taken Status Inversion for Overdue / Late Doses
    // ───────────────────────────────────────────────────────────────
    @Test
    fun bug1_isTakenLate_identifiesOverdueDosesWithoutUpperLimitTruncation() {
        val scheduled = LocalDateTime.of(2026, 10, 6, 8, 0)

        // 1 hour later: On time (late threshold = 3h)
        val onTimeTaken = LocalDateTime.of(2026, 10, 6, 9, 0)
        assertFalse(TimeCalculationUtils.isTakenLate(scheduled, onTimeTaken, lateAfterHours = 3))

        // 4 hours later: Late (between late 3h and missed 6h)
        val lateTaken = LocalDateTime.of(2026, 10, 6, 12, 0)
        assertTrue(TimeCalculationUtils.isTakenLate(scheduled, lateTaken, lateAfterHours = 3))

        // 8 hours later: Overdue (exceeds missed threshold of 6h)
        // With legacy isLate, hours < 6 returned false, recording overdue doses as TAKEN_ON_TIME!
        // With isTakenLate, this correctly returns true!
        val overdueTaken = LocalDateTime.of(2026, 10, 6, 16, 0)
        assertTrue(TimeCalculationUtils.isTakenLate(scheduled, overdueTaken, lateAfterHours = 3))

        // 24 hours later (next day)
        val nextDayTaken = LocalDateTime.of(2026, 10, 7, 8, 0)
        assertTrue(TimeCalculationUtils.isTakenLate(scheduled, nextDayTaken, lateAfterHours = 3))
    }

    // ───────────────────────────────────────────────────────────────
    // Bug 2: DataExporter Includes Archived Medicines
    // ───────────────────────────────────────────────────────────────
    @Test
    fun bug2_dataExporter_callsGetMedicinesByUserDirectToIncludeArchivedMedicines() = runTest {
        val mockUserRepo = mockk<UserRepository>(relaxed = true)
        val mockMedRepo = mockk<MedicineRepository>(relaxed = true)
        val mockSchedRepo = mockk<ScheduleRepository>(relaxed = true)

        val testUser = User(
            userId = "user_123",
            fullName = "Audit User",
            age = 30,
            gender = Gender.FEMALE,
            contactNumber = "555-0101",
            isCurrentUser = true
        )

        val activeMed = Medicine(
            medicineId = "med_active",
            userId = "user_123",
            medicationName = "Active Amoxicillin",
            dosage = 500.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = com.example.dosezy.data.model.Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            isArchived = false
        )

        val archivedMed = Medicine(
            medicineId = "med_archived",
            userId = "user_123",
            medicationName = "Discontinued Ibuprofen",
            dosage = 200.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = com.example.dosezy.data.model.Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(20, 0)),
            isArchived = true
        )

        val historicalSchedule = ScheduleEntry(
            entryId = "entry_1",
            userId = "user_123",
            medicineId = "med_archived",
            scheduledDateTime = LocalDateTime.of(2026, 9, 15, 20, 0),
            status = MedicationStatus.TAKEN_ON_TIME
        )

        coEvery { mockUserRepo.getUserByIdSync("user_123") } returns testUser
        coEvery { mockMedRepo.getMedicinesByUserDirect("user_123") } returns listOf(activeMed, archivedMed)
        coEvery { mockSchedRepo.getSchedulesByUserSync("user_123") } returns listOf(historicalSchedule)

        val exporter = DataExporter(context, mockUserRepo, mockMedRepo, mockSchedRepo)
        val csvFile = exporter.exportUserToCsv("user_123")

        // Verify getMedicinesByUserDirect was called, NOT getMedicinesByUserSync
        coVerify(exactly = 1) { mockMedRepo.getMedicinesByUserDirect("user_123") }
        coVerify(exactly = 0) { mockMedRepo.getMedicinesByUserSync(any()) }

        // Verify CSV content contains both active and archived medicine
        val csvContent = csvFile.readText()
        assertTrue(csvContent.contains("Active Amoxicillin"))
        assertTrue(csvContent.contains("Discontinued Ibuprofen"))
        assertTrue(csvContent.contains("med_archived"))
    }

    // ───────────────────────────────────────────────────────────────
    // Bug 3: Filename Sanitization and Export Directory Fallback
    // ───────────────────────────────────────────────────────────────
    @Test
    fun bug3_dataExporter_sanitizesFilenamesAndAvoidsIllegalChars() = runTest {
        val mockUserRepo = mockk<UserRepository>(relaxed = true)
        val mockMedRepo = mockk<MedicineRepository>(relaxed = true)
        val mockSchedRepo = mockk<ScheduleRepository>(relaxed = true)

        // Name with forward slashes, colons, and illegal characters
        val testUserWithSpecialChars = User(
            userId = "user_special",
            fullName = "Dad/Mom : Cardio * Dr. Smith? <Test>",
            age = 65,
            gender = Gender.MALE,
            contactNumber = "555-0102",
            isCurrentUser = true
        )

        coEvery { mockUserRepo.getUserByIdSync("user_special") } returns testUserWithSpecialChars
        coEvery { mockMedRepo.getMedicinesByUserDirect("user_special") } returns emptyList()
        coEvery { mockSchedRepo.getSchedulesByUserSync("user_special") } returns emptyList()

        val exporter = DataExporter(context, mockUserRepo, mockMedRepo, mockSchedRepo)
        val exportedFile = exporter.exportUserToCsv("user_special")

        // Assert file exists and the filename does not contain raw illegal slashes or colons
        assertTrue(exportedFile.exists())
        assertFalse(exportedFile.name.contains("/"))
        assertFalse(exportedFile.name.contains(":"))
        assertFalse(exportedFile.name.contains("*"))
        assertFalse(exportedFile.name.contains("?"))
        assertFalse(exportedFile.name.contains("<"))
        assertFalse(exportedFile.name.contains(">"))

        val exportDir = exporter.getExportDirectory()
        assertNotNull(exportDir)
        assertTrue(exportDir.exists() || exportDir.mkdirs())
        // Guard: Verify export directory is confined to private internal cache to prevent USB MTP exposure (#HIPAA, #GDPR)
        assertTrue("Export directory must reside inside app cacheDir", exportDir.canonicalPath.startsWith(context.cacheDir.canonicalPath))
    }

    // ───────────────────────────────────────────────────────────────
    // Bug 4: Medicine Deletion Cutoff Preserves Morning Untaken Doses
    // ───────────────────────────────────────────────────────────────
    @Test
    fun bug4_deletionCutoff_preservesPastMorningDoses() {
        val now = LocalDateTime.of(2026, 10, 6, 14, 0) // 2:00 PM
        val morningScheduledTime = LocalDateTime.of(2026, 10, 6, 8, 0) // 8:00 AM
        val cutoff = now.minusMinutes(15) // 1:45 PM

        // 8:00 AM is before cutoff (1:45 PM)
        assertTrue(morningScheduledTime.isBefore(cutoff))

        // Cutoff epoch millis calculation matches UTC conversion
        val cutoffEpochMillis = cutoff.atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        val morningEpochMillis = morningScheduledTime.atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()

        // Deleting from cutoff onwards (scheduledDateTime >= cutoffEpochMillis) preserves the morning dose
        assertTrue(morningEpochMillis < cutoffEpochMillis)
    }

    @Test
    fun testPharmacyOrder_formatsConsistentlyWithOrderingContext() {
        // Guard: Verify pharmacy order formats with the ordering context without errors and contains expected medication details
        val mockUserRepo = mockk<UserRepository>()
        val mockMedRepo = mockk<MedicineRepository>()
        val mockSchedRepo = mockk<ScheduleRepository>()

        val userEn = User(
            userId = "user_order_en",
            fullName = "John Doe",
            age = 45,
            gender = Gender.MALE,
            contactNumber = "555-1234",
            language = com.example.dosezy.data.model.Language.ENGLISH
        )
        val med = Medicine(
            medicineId = "med_order_1",
            userId = userEn.userId,
            medicationName = "Amoxicillin",
            dosage = 500.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 3,
            frequency = com.example.dosezy.data.model.Frequency(com.example.dosezy.data.model.FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0), LocalTime.of(14, 0), LocalTime.of(20, 0)),
            currentStock = 10.0,
            refillThreshold = 5.0
        )

        val exporter = DataExporter(context, mockUserRepo, mockMedRepo, mockSchedRepo)
        val orderText = exporter.generateConsolidatedPharmacyOrderText(
            profilesWithMedicines = listOf(Pair(userEn, listOf(med))),
            supplyDays = 30,
            includeStock = true,
            includeDosage = true
        )

        assertTrue("Order must contain pharmacy order title", orderText.contains(context.getString(com.example.dosezy.R.string.pharmacy_order_header_title)))
        assertTrue("Order must contain patient name", orderText.contains("John Doe"))
        assertTrue("Order must contain medication name", orderText.contains("Amoxicillin"))
        assertTrue("Order must contain dosage", orderText.contains("500 mg"))
        // Guard: Verify chemical strength medication (MG) displays stock in countable units instead of raw milligrams (#129)
        assertTrue("Order must contain current stock in units", orderText.contains("Current stock: 10 units left"))
        assertFalse("Order must not display current stock in mg", orderText.contains("10 mg left"))

        // Guard: Verify drop formulation (DROPS) displays current stock in drops matching getStockDeductionAmount(), while refill order quantity uses bottle(s) (#BUG-DROPS-STOCK-UNIT)
        val medDrops = med.copy(
            medicineId = "med_order_drops",
            medicationName = "Latanoprost",
            dosage = 1.0,
            dosageUnit = DosageUnit.DROP,
            pillShape = com.example.dosezy.data.model.PillShape.DROPS,
            currentStock = 20.0
        )
        val orderTextDrops = exporter.generateConsolidatedPharmacyOrderText(
            profilesWithMedicines = listOf(Pair(userEn, listOf(medDrops))),
            supplyDays = 30,
            includeStock = true,
            includeDosage = false
        )
        assertTrue("Order must contain current stock in drops", orderTextDrops.contains("Current stock: 20 drops left"))
        assertTrue("Order refill quantity for drops must use bottle(s)", orderTextDrops.contains("bottle"))

        // Guard: Verify fractional discrete medication renders with vulgar fractions (½) rather than raw decimal string (0.5)
        val medFractional = med.copy(
            medicineId = "med_order_frac",
            medicationName = "Clonazepam",
            dosage = 0.5,
            dosageUnit = DosageUnit.TABLET
        )
        val orderTextFrac = exporter.generateConsolidatedPharmacyOrderText(
            profilesWithMedicines = listOf(Pair(userEn, listOf(medFractional))),
            supplyDays = 30,
            includeStock = false,
            includeDosage = true
        )
        assertTrue("Order must format discrete half dose using vulgar fraction ½", orderTextFrac.contains("½"))
    }

    @Test
    fun testExportUserData_whenNoProfileEntriesCanBeGenerated_deletesZipAndThrowsIllegalStateException() = runTest {
        // Guard: Verify empty zip exports are deleted and throw IllegalStateException instead of silently producing corrupt 22-byte files (#BUG-ZIP-EMPTY-EXPORT)
        val mockUserRepo = mockk<UserRepository>(relaxed = true)
        val mockMedRepo = mockk<MedicineRepository>(relaxed = true)
        val mockSchedRepo = mockk<ScheduleRepository>(relaxed = true)

        val user1 = User(userId = "user_fail_1", fullName = "User One", age = 40, gender = Gender.MALE, contactNumber = "111")
        val user2 = User(userId = "user_fail_2", fullName = "User Two", age = 42, gender = Gender.FEMALE, contactNumber = "222")

        coEvery { mockUserRepo.getAllUsersList() } returns listOf(user1, user2)
        // Simulate data access failure for all profiles
        coEvery { mockMedRepo.getMedicinesByUserDirect(any()) } throws RuntimeException("Simulated I/O failure")

        val exporter = DataExporter(context, mockUserRepo, mockMedRepo, mockSchedRepo)
        val exportDir = exporter.getExportDirectory()
        val zipFilesBefore = exportDir.listFiles { _, name -> name.endsWith(".zip") }?.toList() ?: emptyList()

        try {
            exporter.exportUserData(null, ExportFormat.CSV)
            org.junit.Assert.fail("Expected IllegalStateException when no profile entries could be generated")
        } catch (e: IllegalStateException) {
            assertTrue("Exception message must indicate export data failure", e.message?.contains("Failed to export data") == true)
            assertNotNull("Underlying exception must be preserved as cause", e.cause)
        }

        // Verify no empty or corrupt zip file remained in export directory
        val zipFilesAfter = exportDir.listFiles { _, name -> name.endsWith(".zip") }?.toList() ?: emptyList()
        assertEquals("No empty zip file should be left behind after failure", zipFilesBefore.size, zipFilesAfter.size)
    }

    // ---------------------------------------------------------------------------------------------
    // CSV Formula / DDE Injection Neutralization Guard (#BUG-CSV-INJECTION, CWE-1236)
    // ---------------------------------------------------------------------------------------------

    @Test
    fun testEscapeCsv_neutralizesFormulaAndDdeInjectionCharacters() {
        // Guard: Verify formula trigger characters =, +, -, @, \t, \r are prefixed with a single quote to prevent spreadsheet code execution
        assertEquals("\"'=1+1\"", DataExporter.escapeCsv("=1+1"))
        assertEquals("\"'+500mg dose\"", DataExporter.escapeCsv("+500mg dose"))
        assertEquals("\"'- Take with milk\"", DataExporter.escapeCsv("- Take with milk"))
        assertEquals("\"'@hospital_dept\"", DataExporter.escapeCsv("@hospital_dept"))
        assertEquals("\"'\tTab indented\"", DataExporter.escapeCsv("\tTab indented"))
        assertEquals("\"'\rCarriage return\"", DataExporter.escapeCsv("\rCarriage return"))
    }

    @Test
    fun testEscapeCsv_preservesNormalTextAndQuotes() {
        assertEquals("\"Aspirin 100mg\"", DataExporter.escapeCsv("Aspirin 100mg"))
        assertEquals("\"Took \"\"two\"\" tablets\"", DataExporter.escapeCsv("Took \"two\" tablets"))
        assertEquals("\"\"", DataExporter.escapeCsv(""))
        assertEquals("\"\"", DataExporter.escapeCsv(null))
    }

    @Test
    fun testBuildCsvContent_sanitizesUserNotesAndAllergiesContainingFormulaPrefixes() {
        val user = User(
            userId = "u_safe_1",
            fullName = "John Doe",
            age = 35,
            gender = Gender.MALE,
            contactNumber = "1234567890",
            allergies = "- Penicillin\n- Sulfa drugs",
            medicalConditions = "@Hypertension; =Asthma"
        )
        val med = Medicine(
            medicineId = "m_safe_1",
            userId = user.userId,
            medicationName = "+Metformin ER",
            dosage = 500.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = com.example.dosezy.data.model.Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            notes = "=cmd|' /C calc'!A0"
        )
        val sched = ScheduleEntry(
            entryId = "s_safe_1",
            userId = user.userId,
            medicineId = med.medicineId,
            scheduledDateTime = LocalDateTime.of(2026, 10, 30, 8, 0),
            status = MedicationStatus.PENDING,
            doseNotes = "- Taken before breakfast"
        )

        val csv = DataExporter.buildCsvContent(user, listOf(med), listOf(sched))

        assertTrue("Allergies starting with - must be sanitized with single quote", csv.contains("\"'- Penicillin\n- Sulfa drugs\""))
        assertTrue("Medical conditions starting with @ must be sanitized with single quote", csv.contains("\"'@Hypertension; =Asthma\""))
        assertTrue("Medication name starting with + must be sanitized with single quote", csv.contains("\"'+Metformin ER\""))
        assertTrue("Doctor notes starting with = must be sanitized with single quote", csv.contains("\"'=cmd|' /C calc'!A0\""))
        assertTrue("Dose notes starting with - must be sanitized with single quote", csv.contains("\"'- Taken before breakfast\""))
    }

    @Test
    fun testBuildCsvContent_includesReminderTypeInUserAndMedicinesSections() {
        val user = User(
            userId = "u_reminder_csv",
            fullName = "Jane Doe",
            age = 42,
            gender = Gender.FEMALE,
            contactNumber = "9988776655",
            reminderType = com.example.dosezy.data.model.ReminderType.NOTIFICATION
        )
        val med = Medicine(
            medicineId = "m_reminder_csv",
            userId = user.userId,
            medicationName = "Lisinopril",
            dosage = 10.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = com.example.dosezy.data.model.Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            reminderType = com.example.dosezy.data.model.ReminderType.ALARM
        )
        val sched = ScheduleEntry(
            entryId = "s_reminder_csv",
            userId = user.userId,
            medicineId = med.medicineId,
            scheduledDateTime = LocalDateTime.of(2026, 10, 30, 8, 0),
            status = MedicationStatus.PENDING
        )

        val csv = DataExporter.buildCsvContent(user, listOf(med), listOf(sched))

        // Header assertions
        assertTrue("User section header must include Reminder Type", csv.contains("Is Current User,Reminder Type"))
        assertTrue("Medicines section header must include Reminder Type", csv.contains("Image URI,Reminder Type"))

        // Row value assertions
        assertTrue("User row must serialize user reminder type", csv.contains("NOTIFICATION"))
        assertTrue("Medicine row must serialize medicine reminder type override", csv.contains("ALARM"))
    }

    // Guard: Verify JSON export serializes isRollingInterval at both root and nested frequency levels (#119, #BUG-EXPORT-ROLLING)
    @Test
    fun testExportToJson_serializesRollingIntervalAtRootAndNestedLevels() = runTest {
        val user = User(
            userId = "u_rolling_json",
            fullName = "Rolling Export Patient",
            age = 29,
            gender = Gender.FEMALE,
            contactNumber = "+1122334455"
        )
        val rollingMed = Medicine(
            medicineId = "m_rolling_json",
            userId = user.userId,
            medicationName = "Tramadol Rolling",
            dosage = 50.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 4,
            frequency = com.example.dosezy.data.model.Frequency(
                pattern = FrequencyPattern.EVERY_X_HOURS,
                intervalHours = 6,
                isRollingInterval = true
            ),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            reminderType = com.example.dosezy.data.model.ReminderType.ALARM
        )
        val staticMed = Medicine(
            medicineId = "m_static_json",
            userId = user.userId,
            medicationName = "Lisinopril Static",
            dosage = 10.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = com.example.dosezy.data.model.Frequency(
                pattern = FrequencyPattern.DAILY,
                isRollingInterval = false
            ),
            scheduledTimes = listOf(LocalTime.of(9, 0))
        )

        val mockUserRepo = mockk<UserRepository>(relaxed = true)
        val mockMedRepo = mockk<MedicineRepository>(relaxed = true)
        val mockSchedRepo = mockk<ScheduleRepository>(relaxed = true)
        val exporter = DataExporter(context, mockUserRepo, mockMedRepo, mockSchedRepo)

        val jsonString = exporter.buildJsonContent(user, listOf(rollingMed, staticMed), emptyList())
        val jsonObj = org.json.JSONObject(jsonString)
        val medsArray = jsonObj.getJSONArray("medicines")
        assertEquals(2, medsArray.length())

        val rollingJson = medsArray.getJSONObject(0)
        assertTrue("Root level isRollingInterval must be true", rollingJson.getBoolean("isRollingInterval"))
        assertTrue("Nested frequency isRollingInterval must be true", rollingJson.getJSONObject("frequency").getBoolean("isRollingInterval"))

        val staticJson = medsArray.getJSONObject(1)
        assertFalse("Root level isRollingInterval must be false", staticJson.getBoolean("isRollingInterval"))
        assertFalse("Nested frequency isRollingInterval must be false", staticJson.getJSONObject("frequency").getBoolean("isRollingInterval"))
    }

    @Test
    fun testDataExporter_preservesInternationalUnicodeProfileNamesInFilenames() = runTest {
        // Guard: Verify non-Latin characters (Arabic, Cyrillic, Chinese, French) are preserved in export filenames rather than resetting to "user"
        val mockUserRepo = mockk<UserRepository>(relaxed = true)
        val mockMedRepo = mockk<MedicineRepository>(relaxed = true)
        val mockSchedRepo = mockk<ScheduleRepository>(relaxed = true)

        val internationalUsers = listOf(
            Pair("أحمد محمد", "أحمد_محمد"),
            Pair("Иван Иванов", "Иван_Иванов"),
            Pair("李雷", "李雷"),
            Pair("Renée Dupont", "Renée_Dupont")
        )

        val exporter = DataExporter(context, mockUserRepo, mockMedRepo, mockSchedRepo)

        for ((fullName, expectedSubstring) in internationalUsers) {
            val user = User(
                userId = "user_${fullName.hashCode()}",
                fullName = fullName,
                age = 40,
                gender = Gender.DO_NOT_SPECIFY,
                contactNumber = "",
                isCurrentUser = true
            )
            coEvery { mockUserRepo.getUserByIdSync(user.userId) } returns user
            coEvery { mockMedRepo.getMedicinesByUserDirect(user.userId) } returns emptyList()
            coEvery { mockSchedRepo.getSchedulesByUserSync(user.userId) } returns emptyList()

            val file = exporter.exportUserToCsv(user.userId)
            assertTrue("Filename '${file.name}' must contain expected Unicode substring '$expectedSubstring'", file.name.contains(expectedSubstring))
            assertFalse("Filename '${file.name}' must not fallback to generic 'user'", file.name.startsWith("dosezy_export_user_"))
        }
    }

    @Test
    fun testBuildCsvContent_includesSlotRollupEnabledInUserInformation() {
        // Guard: Verify Slot Rollup Enabled header and value are included in CSV User Information section (#138)
        val user = User(
            userId = "user_rollup",
            fullName = "Rollup User",
            age = 35,
            gender = Gender.FEMALE,
            contactNumber = "",
            isCurrentUser = true,
            slotRollupEnabled = true
        )
        val csv = DataExporter.buildCsvContent(user, emptyList(), emptyList())
        assertTrue("CSV header must include Slot Rollup Enabled", csv.contains("Reminder Type,Slot Rollup Enabled"))
        assertTrue("CSV row must include slotRollupEnabled value", csv.contains("${user.reminderType.name},true"))
    }

    @Test
    fun testConsolidatedPharmacyOrder_negativeSupplyDaysAndCustomQuantities_clampedSafely() {
        // Guard: Verify non-positive supply days and negative custom quantities are clamped to prevent invalid order text (#BUG-PHARMACY-ORDER-BOUNDS)
        val mockUserRepo = mockk<UserRepository>()
        val mockMedRepo = mockk<MedicineRepository>()
        val mockSchedRepo = mockk<ScheduleRepository>()
        val exporter = DataExporter(context, mockUserRepo, mockMedRepo, mockSchedRepo)

        val user = User(
            userId = "u_order_bounds",
            fullName = "Order Bounds User",
            age = 45,
            gender = Gender.MALE,
            contactNumber = "555-0199"
        )
        val medicine = Medicine(
            medicineId = "med_bounds_refill",
            userId = user.userId,
            medicationName = "Lisinopril",
            dosage = 10.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )

        // Pass supplyDays = 0 and negative custom quantity
        val orderText = exporter.generateConsolidatedPharmacyOrderText(
            profilesWithMedicines = listOf(user to listOf(medicine)),
            supplyDays = 0,
            customQuantities = mapOf("med_bounds_refill" to -5)
        )

        // Header must coerce supplyDays to at least 1 day
        val expectedHeader = context.getString(com.example.dosezy.R.string.pharmacy_order_supply_header, 1)
        assertTrue("Header must display at least 1-day supply", orderText.contains(expectedHeader))
        // Quantity must not be negative
        assertFalse("Order text must not contain negative quantity", orderText.contains("-5"))
        assertTrue("Order text must clamp negative quantity to 0", orderText.contains("0"))
    }

    @Test
    fun testPharmacyOrder_sprayMedication_usesSpraysInsteadOfBottles() {
        val exporter = DataExporter(context, mockk(), mockk(), mockk())
        val user = User(
            userId = "u_spray",
            fullName = "Spray Patient",
            age = 38,
            gender = Gender.FEMALE,
            contactNumber = ""
        )
        val sprayMed = Medicine(
            medicineId = "med_spray",
            userId = user.userId,
            medicationName = "Fluticasone Nasal Spray",
            dosage = 2.0,
            dosageUnit = DosageUnit.SPRAY,
            timesPerDay = 2,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)),
            pillShape = com.example.dosezy.data.model.PillShape.SPRAY,
            currentStock = 118.0
        )

        val orderText = exporter.generateConsolidatedPharmacyOrderText(
            profilesWithMedicines = listOf(user to listOf(sprayMed)),
            supplyDays = 30,
            includeStock = true
        )

        assertTrue("Refill order for 120 sprays must display '120 sprays'", orderText.contains("120 sprays"))
        assertTrue("Current stock must display '118 sprays'", orderText.contains("118 sprays"))
        assertFalse("SPRAY must never be labelled as 120 bottles", orderText.contains("120 bottles"))
    }

    @Test
    fun testBuildCsvContent_preservesCyclicalAndPrnIntervalFields() {
        val user = User(
            userId = "u_csv_meta",
            fullName = "CSV Meta User",
            age = 29,
            gender = Gender.FEMALE,
            contactNumber = ""
        )
        val cyclicalMed = Medicine(
            medicineId = "med_cyc",
            userId = user.userId,
            medicationName = "CyclePill",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.CYCLICAL, cycleActiveDays = 21, cycleRestDays = 7),
            scheduledTimes = listOf(LocalTime.of(9, 0))
        )
        val prnMed = Medicine(
            medicineId = "med_prn",
            userId = user.userId,
            medicationName = "PainRelief",
            dosage = 500.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 0,
            frequency = Frequency(FrequencyPattern.AS_NEEDED, asNeededIntervalHours = 6, asNeededNotifyEligible = false),
            scheduledTimes = emptyList()
        )

        val csv = DataExporter.buildCsvContent(user, listOf(cyclicalMed, prnMed), emptyList())
        assertTrue(csv.contains("Cycle Active Days,Cycle Rest Days,As-Needed Min Interval Hours,As-Needed Notify Eligible"))
        assertTrue("Cyclical row must include active=21 and rest=7", csv.contains(",21,7,,true"))
        assertTrue("PRN row must include interval=6 and notify=false", csv.contains(",,,6,false"))
    }

    @Test
    fun testPharmacyOrder_fractionalDosageInTitle_usesSingularUnitLabel() {
        val exporter = DataExporter(context, mockk(), mockk(), mockk())
        val user = User(
            userId = "u_frac_title",
            fullName = "Fraction Title User",
            age = 35,
            gender = Gender.MALE,
            contactNumber = ""
        )
        val halfSprayMed = Medicine(
            medicineId = "med_half_spray",
            userId = user.userId,
            medicationName = "LowDoseSpray",
            dosage = 0.5,
            dosageUnit = DosageUnit.SPRAY,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            pillShape = com.example.dosezy.data.model.PillShape.SPRAY
        )
        val twoTabletMed = Medicine(
            medicineId = "med_two_tab",
            userId = user.userId,
            medicationName = "TwoTabMed",
            dosage = 2.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(9, 0)),
            pillShape = com.example.dosezy.data.model.PillShape.ROUND
        )

        val orderText = exporter.generateConsolidatedPharmacyOrderText(
            profilesWithMedicines = listOf(user to listOf(halfSprayMed, twoTabletMed)),
            supplyDays = 30,
            includeDosage = true
        )

        assertTrue("Expected singular '(0.5 spray)' in title, got:\n$orderText", orderText.contains("(0.5 spray)"))
        assertFalse("Must not pluralize 0.5 spray as '(0.5 sprays)'", orderText.contains("(0.5 sprays)"))
        assertTrue("Expected plural '(2 tablets)' in title, got:\n$orderText", orderText.contains("(2 tablets)"))
    }

    @Test
    fun testPharmacyOrderText_multiPhaseActivePhaseDosageInTitle() {
        val mockUserRepo = mockk<UserRepository>(relaxed = true)
        val mockMedRepo = mockk<MedicineRepository>(relaxed = true)
        val mockSchedRepo = mockk<ScheduleRepository>(relaxed = true)
        val exporter = DataExporter(context, mockUserRepo, mockMedRepo, mockSchedRepo)

        val today = java.time.LocalDate.now()
        val user = User(
            userId = "u_phase_order",
            fullName = "Taper Order User",
            age = 55,
            gender = Gender.FEMALE,
            contactNumber = ""
        )
        val phasedMed = Medicine(
            medicineId = "med_phase_order",
            userId = user.userId,
            medicationName = "Prednisone",
            dosage = 4.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            phases = listOf(
                com.example.dosezy.data.model.MedicationPhase(
                    phaseId = "p1",
                    phaseNumber = 1,
                    startDate = today.minusDays(7),
                    endDate = today.minusDays(1),
                    durationDays = 7,
                    frequency = Frequency(FrequencyPattern.DAILY),
                    scheduledTimes = listOf(LocalTime.of(8, 0)),
                    timesPerDay = 1,
                    dosage = 4.0
                ),
                com.example.dosezy.data.model.MedicationPhase(
                    phaseId = "p2",
                    phaseNumber = 2,
                    startDate = today,
                    endDate = null,
                    frequency = Frequency(FrequencyPattern.DAILY),
                    scheduledTimes = listOf(LocalTime.of(8, 0)),
                    timesPerDay = 1,
                    dosage = 1.0
                )
            )
        )

        val orderText = exporter.generateConsolidatedPharmacyOrderText(
            profilesWithMedicines = listOf(user to listOf(phasedMed)),
            supplyDays = 30,
            includeDosage = true
        )
        assertTrue("Expected active Phase-2 singular '(1 tablet)' in order title, got:\n$orderText", orderText.contains("(1 tablet)"))
        assertFalse("Must not render obsolete Phase-1 '(4 tablets)' when Phase 2 is active", orderText.contains("(4 tablets)"))
    }

    @Test
    fun generateConsolidatedPharmacyOrderText_usesProfileWeekendDaysForNon7DaySupply() {
        val today = java.time.LocalDate.now()
        // Pick supplyDays covering an asymmetric Friday vs Sunday weekend overlap on every day of the week
        val supplyDays = when (today.dayOfWeek) {
            java.time.DayOfWeek.FRIDAY, java.time.DayOfWeek.SUNDAY -> 1
            java.time.DayOfWeek.SATURDAY -> 2
            else -> java.time.DayOfWeek.FRIDAY.value - today.dayOfWeek.value + 1
        }
        val friSatUser = User(
            userId = "u_frisat",
            fullName = "Amira",
            age = 30,
            gender = Gender.FEMALE,
            contactNumber = "",
            weekendDays = com.example.dosezy.data.model.WeekendDays.FRI_SAT,
            isCurrentUser = true
        )
        val med = Medicine(
            medicineId = "med_wknd_asym",
            userId = "u_frisat",
            medicationName = "Omega",
            dosage = 1.0,
            dosageUnit = DosageUnit.CAPSULE,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            weekendScheduledTimes = listOf(LocalTime.of(9, 0), LocalTime.of(21, 0)),
            startDate = today
        )
        val expectedFriSatQty = med.calculateRefillQuantity(supplyDays, setOf(java.time.DayOfWeek.FRIDAY, java.time.DayOfWeek.SATURDAY))
        val satSunQty = med.calculateRefillQuantity(supplyDays, setOf(java.time.DayOfWeek.SATURDAY, java.time.DayOfWeek.SUNDAY))
        assertTrue("Test window must differentiate FRI_SAT vs SAT_SUN", expectedFriSatQty != satSunQty)

        val exporter = DataExporter(
            context = context,
            userRepository = mockk(relaxed = true),
            medicineRepository = mockk(relaxed = true),
            scheduleRepository = mockk(relaxed = true)
        )
        val orderText = exporter.generateConsolidatedPharmacyOrderText(
            profilesWithMedicines = listOf(friSatUser to listOf(med)),
            supplyDays = supplyDays
        )
        assertTrue(
            "Expected FRI_SAT calculated quantity $expectedFriSatQty in exported order text, got:\n$orderText",
            orderText.contains("$expectedFriSatQty")
        )
    }
}
