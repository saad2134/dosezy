package com.example.dosezy.data.export

import android.content.Context
import android.content.Intent
import android.graphics.pdf.PdfDocument
import android.os.Build
import androidx.annotation.RequiresApi
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.getLocalizedName
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.model.User
import com.example.dosezy.data.repository.MedicineRepository
import com.example.dosezy.data.repository.ScheduleRepository
import com.example.dosezy.data.repository.UserRepository
import com.example.dosezy.ui.components.ExportFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DataExporter(
    private val context: Context,
    private val userRepository: UserRepository,
    private val medicineRepository: MedicineRepository,
    private val scheduleRepository: ScheduleRepository,
    private val pdfReportGenerator: PdfReportGenerator = PdfReportGenerator(context)
) {

    suspend fun getActiveMedicinesForUser(userId: String): List<Medicine> {
        return medicineRepository.getMedicinesByUserSync(userId).filter { !it.isArchived }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun exportUserData(userId: String?, format: ExportFormat): File = withContext(Dispatchers.IO) {
        val allUsers = userRepository.getAllUsersList()
        val targetUser = if (userId != null) userRepository.getUserByIdSync(userId) else null

        if (targetUser != null) {
            when (format) {
                ExportFormat.CSV -> exportUserToCsv(targetUser.userId)
                ExportFormat.JSON -> exportUserToJson(targetUser.userId)
                ExportFormat.PDF -> exportUserToPdf(targetUser.userId)
            }
        } else {
            if (allUsers.size == 1) {
                when (format) {
                    ExportFormat.CSV -> exportUserToCsv(allUsers.first().userId)
                    ExportFormat.JSON -> exportUserToJson(allUsers.first().userId)
                    ExportFormat.PDF -> exportUserToPdf(allUsers.first().userId)
                }
            } else {
                createUsersZipFormatted(allUsers, format)
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun exportAllUsersToCsv(): File = exportUserData(null, ExportFormat.CSV)

    // Guard: Strip directory separators and illegal filesystem characters while preserving international Unicode letters (\p{L}) and numbers (\p{N}) to prevent renaming non-Latin patient profiles to "user"
    private fun sanitizeFileName(name: String): String {
        val clean = name.trim().replace(Regex("[^\\p{L}\\p{N}._-]"), "_").trim('_', '.')
        return clean.ifBlank { "user" }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun exportUserToCsv(userId: String): File = withContext(Dispatchers.IO) {
        val user = userRepository.getUserByIdSync(userId) ?: throw Exception("User not found")
        // Guard: Use getMedicinesByUserDirect to include archived/discontinued medicines and prevent broken foreign key references in historical exports
        val medicines = medicineRepository.getMedicinesByUserDirect(userId)
        val schedules = scheduleRepository.getSchedulesByUserSync(userId)

        val timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
        val safeName = sanitizeFileName(user.fullName)
        val fileName = "dosezy_export_${safeName}_$timestamp.csv"

        val csvContent = buildCsvContent(user, medicines, schedules)
        return@withContext saveExportToFile(csvContent, fileName)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun exportUserToJson(userId: String): File = withContext(Dispatchers.IO) {
        val user = userRepository.getUserByIdSync(userId) ?: throw Exception("User not found")
        // Guard: Use getMedicinesByUserDirect to include archived/discontinued medicines and prevent broken foreign key references in historical exports
        val medicines = medicineRepository.getMedicinesByUserDirect(userId)
        val schedules = scheduleRepository.getSchedulesByUserSync(userId)

        val timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
        val safeName = sanitizeFileName(user.fullName)
        val fileName = "dosezy_export_${safeName}_$timestamp.json"

        val jsonContent = buildJsonContent(user, medicines, schedules)
        return@withContext saveExportToFile(jsonContent, fileName)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun exportUserToPdf(userId: String): File = withContext(Dispatchers.IO) {
        val user = userRepository.getUserByIdSync(userId) ?: throw Exception("User not found")
        // Guard: Use getMedicinesByUserDirect to include archived/discontinued medicines and prevent "Unknown" labels in historical reports
        val medicines = medicineRepository.getMedicinesByUserDirect(userId)
        val schedules = scheduleRepository.getSchedulesByUserSync(userId)

        val timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
        val safeName = sanitizeFileName(user.fullName)
        val fileName = "dosezy_report_${safeName}_$timestamp.pdf"

        val pdfDoc = pdfReportGenerator.buildPdfDocument(user, medicines, schedules)
        // Guard: Close native Skia PdfDocument in finally block to prevent C++ memory and file descriptor leaks on I/O failures
        try {
            // Guard: Use getExportDirectory() fallback to filesDir when externalFilesDir is null/unmounted to prevent NPE
            val exportDir = getExportDirectory()
            val file = File(exportDir, fileName)
            FileOutputStream(file).use { out ->
                pdfDoc.writeTo(out)
            }
            return@withContext file
        } finally {
            pdfDoc.close()
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private suspend fun createUsersZipFormatted(users: List<User>, format: ExportFormat): File = withContext(Dispatchers.IO) {
        val timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
        // Guard: Use getExportDirectory() fallback to filesDir when externalFilesDir is null/unmounted to prevent NPE
        val exportDir = getExportDirectory()
        val zipFile = File(exportDir, "dosezy_export_$timestamp.zip")

        val usedFolders = mutableSetOf<String>()
        var writtenCount = 0
        var lastException: Exception? = null
        FileOutputStream(zipFile).use { fileOutputStream ->
            ZipOutputStream(fileOutputStream).use { zipOutputStream ->
                users.forEach { user ->
                    try {
                        // Guard: Use getMedicinesByUserDirect to include archived/discontinued medicines
                        val medicines = medicineRepository.getMedicinesByUserDirect(user.userId)
                        val schedules = scheduleRepository.getSchedulesByUserSync(user.userId)

                        // Guard: Deduplicate zip entry folder names across multi-user exports to prevent ZipException duplicate entry drops
                        var baseFolder = sanitizeFileName(user.fullName)
                        if (usedFolders.contains(baseFolder)) {
                            baseFolder = "${baseFolder}_${user.userId.take(6)}"
                        }
                        usedFolders.add(baseFolder)
                        val userFolder = baseFolder

                        when (format) {
                            ExportFormat.CSV -> {
                                val content = buildCsvContent(user, medicines, schedules)
                                val entry = ZipEntry("$userFolder/medication_data.csv")
                                zipOutputStream.putNextEntry(entry)
                                // Guard: Explicitly specify UTF-8 charset to prevent corrupted non-ASCII characters in zip exports on devices with non-UTF-8 default charsets
                                zipOutputStream.write(content.toByteArray(Charsets.UTF_8))
                                zipOutputStream.closeEntry()
                                writtenCount++
                            }
                            ExportFormat.JSON -> {
                                val content = buildJsonContent(user, medicines, schedules)
                                val entry = ZipEntry("$userFolder/medication_data.json")
                                zipOutputStream.putNextEntry(entry)
                                // Guard: Explicitly specify UTF-8 charset to prevent corrupted non-ASCII characters in zip exports on devices with non-UTF-8 default charsets
                                zipOutputStream.write(content.toByteArray(Charsets.UTF_8))
                                zipOutputStream.closeEntry()
                                writtenCount++
                            }
                            ExportFormat.PDF -> {
                                val pdfDoc = pdfReportGenerator.buildPdfDocument(user, medicines, schedules)
                                // Guard: Create collision-free temporary PDF file with deleteOnExit to prevent concurrent export file lock collisions and uncollected cache files (#BUG-EXPORT-TEMP-FILE)
                                val tempPdf = File.createTempFile("dosezy_export_${user.userId}_", ".pdf", context.cacheDir)
                                tempPdf.deleteOnExit()
                                try {
                                    FileOutputStream(tempPdf).use { pdfDoc.writeTo(it) }

                                    val entry = ZipEntry("$userFolder/health_report.pdf")
                                    zipOutputStream.putNextEntry(entry)
                                    // Guard: Stream tempPdf to zipOutputStream to prevent high heap byte array allocation and OOM on low-memory devices
                                    tempPdf.inputStream().use { input ->
                                        input.copyTo(zipOutputStream)
                                    }
                                    zipOutputStream.closeEntry()
                                    writtenCount++
                                } finally {
                                    // Guard: Ensure native Skia PdfDocument is closed to prevent memory leaks on exception
                                    try {
                                        pdfDoc.close()
                                    } catch (_: Exception) {}
                                    // Guard: Ensure temporary PDF file in cacheDir is deleted even if zip write throws an exception to prevent cache leak
                                    tempPdf.delete()
                                }
                            }
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                        lastException = e
                    }
                }
            }
        }

        // Guard: Verify at least one profile was written; delete empty zip and throw exception to prevent silent export failure (#BUG-ZIP-EMPTY-EXPORT)
        if (writtenCount == 0) {
            try { zipFile.delete() } catch (_: Exception) {}
            throw IllegalStateException("Failed to export data: no profile entries could be generated", lastException)
        }

        return@withContext zipFile
    }

    @RequiresApi(Build.VERSION_CODES.O)
    internal fun buildJsonContent(user: User, medicines: List<Medicine>, schedules: List<ScheduleEntry>): String {
        val root = JSONObject()
        root.put("appName", "Dosezy")
        root.put("appVersion", com.example.dosezy.BuildConfig.VERSION_NAME)
        root.put("exportedAt", LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))

        val userObj = JSONObject()
        userObj.put("userId", user.userId)
        userObj.put("fullName", user.fullName)
        userObj.put("age", user.age)
        userObj.put("gender", user.gender.name)
        userObj.put("contactNumber", user.contactNumber)
        userObj.put("profilePicPath", user.profilePicPath ?: "")
        userObj.put("avatarIcon", user.avatarIcon ?: "")
        userObj.put("avatarColor", user.avatarColor ?: "")
        userObj.put("isCurrentUser", user.isCurrentUser)
        userObj.put("theme", user.theme.name)
        userObj.put("timeFormat", user.timeFormat.name)
        userObj.put("language", user.language.name)
        userObj.put("considerLateAfter", user.considerLateAfter)
        userObj.put("considerMissedAfter", user.considerMissedAfter)
        userObj.put("snoozeDuration", user.snoozeDuration)
        userObj.put("allergies", user.allergies ?: "")
        userObj.put("medicalConditions", user.medicalConditions ?: "")
        userObj.put("naggingRemindersEnabled", user.naggingRemindersEnabled)
        userObj.put("naggingIntervalMinutes", user.naggingIntervalMinutes)
        userObj.put("naggingMaxRepeats", user.naggingMaxRepeats)
        userObj.put("alarmSound", user.alarmSound.name)
        userObj.put("customAlarmSoundPath", user.customAlarmSoundPath ?: "")
        userObj.put("customAlarmSoundTitle", user.customAlarmSoundTitle ?: "")
        userObj.put("alarmDurationSeconds", user.alarmDurationSeconds)
        userObj.put("allowDoseSkipping", user.allowDoseSkipping)
        userObj.put("allowCustomDoseTime", user.allowCustomDoseTime)
        userObj.put("allowDoseAdjustment", user.allowDoseAdjustment)
        userObj.put("hideAddMedicineNavButton", user.hideAddMedicineNavButton)
        userObj.put("allowDoseUndo", user.allowDoseUndo)
        userObj.put("allowDoseNotes", user.allowDoseNotes)
        userObj.put("promptDoseNotes", user.promptDoseNotes)
        // Guard: Explicitly serialize slideActionsEnabled, timelineModeEnabled, and thickerCalendarDayHighlight to prevent dropping UI preferences on backup restore
        userObj.put("slideActionsEnabled", user.slideActionsEnabled)
        userObj.put("timelineModeEnabled", user.timelineModeEnabled)
        userObj.put("thickerCalendarDayHighlight", user.thickerCalendarDayHighlight)
        // Guard: Explicitly serialize intake safeguard preferences to retain ADHD support settings on backup restore (#104)
        userObj.put("intakeSafeguardEnabled", user.intakeSafeguardEnabled)
        userObj.put("intakeCountdownSeconds", user.intakeCountdownSeconds)
        // Guard: Explicitly serialize lockscreen privacy and custom snooze popup settings on backup restore
        userObj.put("lockscreenDetailsEnabled", user.lockscreenDetailsEnabled)
        userObj.put("customSnoozePopupEnabled", user.customSnoozePopupEnabled)
        // Guard: Explicitly serialize reminderType to retain user alert delivery preference on backup restore (#111)
        userObj.put("reminderType", user.reminderType.name)
        // Guard: Explicitly serialize slotRollupEnabled, notificationIconStyle, and weekendDays to retain preferences on backup restore (#138, #184, #191)
        userObj.put("slotRollupEnabled", user.slotRollupEnabled)
        userObj.put("notificationIconStyle", user.notificationIconStyle.name)
        userObj.put("weekendDays", user.weekendDays.name)
        root.put("user", userObj)

        val medArray = JSONArray()
        medicines.forEach { med ->
            val mObj = JSONObject()
            mObj.put("medicineId", med.medicineId)
            // Guard: Explicitly serialize userId for medicine to retain profile relational integrity in export backups
            mObj.put("userId", med.userId)
            mObj.put("medicationName", med.medicationName)
            mObj.put("dosage", med.dosage)
            mObj.put("dosageUnit", med.dosageUnit.name)
            mObj.put("timesPerDay", med.timesPerDay)
            mObj.put("frequencyPattern", med.frequency.pattern.name)
            mObj.put("daysPerWeek", med.frequency.daysPerWeek)
            mObj.put("daysPerMonth", med.frequency.daysPerMonth)
            med.frequency.selectedDaysOfWeek?.let { days ->
                val arr = JSONArray()
                days.forEach { arr.put(it) }
                mObj.put("selectedDaysOfWeek", arr)
            }
            med.frequency.selectedDaysOfMonth?.let { days ->
                val arr = JSONArray()
                days.forEach { arr.put(it) }
                mObj.put("selectedDaysOfMonth", arr)
            }
            mObj.put("intervalHours", med.frequency.intervalHours)
            mObj.put("intervalMinutes", med.frequency.intervalMinutes)
            mObj.put("intervalDays", med.frequency.intervalDays)
            mObj.put("intervalWeeks", med.frequency.intervalWeeks)
            // Guard: Explicitly export rolling interval setting at root level for flat JSON compatibility and BackupRestoreManager fallback (#119, #BUG-EXPORT-ROLLING)
            mObj.put("isRollingInterval", med.frequency.isRollingInterval)
            mObj.put("cycleActiveDays", med.frequency.cycleActiveDays)
            mObj.put("cycleRestDays", med.frequency.cycleRestDays)
            mObj.put("asNeededIntervalHours", med.frequency.asNeededIntervalHours)
            mObj.put("asNeededNotifyEligible", med.frequency.asNeededNotifyEligible)

            // Guard: Serialize nested frequency object alongside top-level keys for dual compatibility with Gson and BackupRestoreManager
            val freqObj = JSONObject()
            freqObj.put("pattern", med.frequency.pattern.name)
            freqObj.put("daysPerWeek", med.frequency.daysPerWeek)
            freqObj.put("daysPerMonth", med.frequency.daysPerMonth)
            med.frequency.selectedDaysOfWeek?.let { days ->
                val arr = JSONArray()
                days.forEach { arr.put(it) }
                freqObj.put("selectedDaysOfWeek", arr)
            }
            med.frequency.selectedDaysOfMonth?.let { days ->
                val arr = JSONArray()
                days.forEach { arr.put(it) }
                freqObj.put("selectedDaysOfMonth", arr)
            }
            freqObj.put("intervalHours", med.frequency.intervalHours)
            freqObj.put("intervalMinutes", med.frequency.intervalMinutes)
            freqObj.put("intervalDays", med.frequency.intervalDays)
            freqObj.put("intervalWeeks", med.frequency.intervalWeeks)
            // Guard: Explicitly export rolling interval setting so restored backup preserves dynamic intake spacing (#119)
            freqObj.put("isRollingInterval", med.frequency.isRollingInterval)
            freqObj.put("cycleActiveDays", med.frequency.cycleActiveDays)
            freqObj.put("cycleRestDays", med.frequency.cycleRestDays)
            freqObj.put("asNeededIntervalHours", med.frequency.asNeededIntervalHours)
            freqObj.put("asNeededNotifyEligible", med.frequency.asNeededNotifyEligible)
            mObj.put("frequency", freqObj)
            mObj.put("scheduledTimes", JSONArray(med.scheduledTimes.map { it.toString() }))
            med.weekendScheduledTimes?.takeIf { it.isNotEmpty() }?.let { wk ->
                mObj.put("weekendScheduledTimes", JSONArray(wk.map { it.toString() }))
            }
            mObj.put("imageUri", med.imageUri ?: "")
            mObj.put("currentStock", med.currentStock)
            mObj.put("refillThreshold", med.refillThreshold)
            med.sharedStockId?.let { mObj.put("sharedStockId", it) }
            mObj.put("autoDeductOnTake", med.autoDeductOnTake)
            mObj.put("pillShape", med.pillShape.name)
            mObj.put("pillColor", med.pillColor)
            mObj.put("notes", med.notes ?: "")
            mObj.put("startDate", med.startDate?.toString() ?: "")
            mObj.put("endDate", med.endDate?.toString() ?: "")
            mObj.put("durationDays", med.durationDays)
            mObj.put("isArchived", med.isArchived)
            // Guard: Explicitly serialize per-medicine reminderType override to retain alert delivery settings on backup restore (#111)
            med.reminderType?.let { mObj.put("reminderType", it.name) }
            med.medicationForm?.let { mObj.put("medicationForm", it.name) }
            med.customDosages?.let { cd ->
                val cdObj = JSONObject()
                cd.forEach { (timeStr, dosageVal) ->
                    cdObj.put(timeStr, dosageVal)
                }
                mObj.put("customDosages", cdObj)
            }
            med.phases?.takeIf { it.isNotEmpty() }?.let { phases ->
                val phasesJson = com.example.dosezy.data.converters.Converters().fromMedicationPhaseList(phases)
                if (!phasesJson.isNullOrBlank()) {
                    mObj.put("phases", JSONArray(phasesJson))
                }
            }
            medArray.put(mObj)
        }
        root.put("medicines", medArray)

        val schedArray = JSONArray()
        schedules.forEach { sch ->
            val sObj = JSONObject()
            sObj.put("entryId", sch.entryId)
            // Guard: Explicitly serialize userId on schedule entry so deserialization and external backups preserve user profile linkage
            sObj.put("userId", sch.userId)
            sObj.put("medicineId", sch.medicineId)
            sObj.put("scheduledDateTime", sch.scheduledDateTime.toString())
            sObj.put("status", sch.status.name)
            // Guard: Omit null fields rather than writing empty strings to prevent ambiguous import semantics (null vs explicitly-cleared)
            sch.skipReason?.let { sObj.put("skipReason", it) }
            sch.takenAt?.let { sObj.put("takenAt", it.toString()) }
            if (sch.dosage != null) {
                sObj.put("dosage", sch.dosage)
            }
            sch.doseNotes?.let { sObj.put("doseNotes", it) }
            schedArray.put(sObj)
        }
        root.put("schedules", schedArray)

        return root.toString(4)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    internal fun buildPdfDocument(user: User, medicines: List<Medicine>, schedules: List<ScheduleEntry>): PdfDocument {
        return pdfReportGenerator.buildPdfDocument(user, medicines, schedules)
    }

    companion object {
        // Guard: Neutralize CSV formula/DDE injection for strings starting with =, +, -, @, \t, \r to prevent remote code execution or spreadsheet formula errors (#BUG-CSV-INJECTION, CWE-1236)
        internal fun escapeCsv(value: Any?): String {
            val str = value?.toString() ?: ""
            val sanitized = if (str.isNotEmpty() && (str.startsWith("=") || str.startsWith("+") || str.startsWith("-") || str.startsWith("@") || str.startsWith("\t") || str.startsWith("\r"))) {
                "'$str"
            } else {
                str
            }
            return "\"${sanitized.replace("\"", "\"\"")}\""
        }

        // Guard: Prepend UTF-8 BOM (\uFEFF) so desktop spreadsheet software (Excel on Windows) auto-detects UTF-8 and renders non-Latin medical text without mojibake
        internal fun buildCsvContent(user: User, medicines: List<Medicine>, schedules: List<ScheduleEntry>): String {
            val csvBuilder = StringBuilder("\uFEFF")

            // User Information Section
            csvBuilder.append("USER INFORMATION\n")
            // Guard: Include Reminder Type, Slot Rollup, Avatar fields, Notification Icon Style, and Weekend Days in user CSV section (#111, #138, #184, #185, #191)
            csvBuilder.append("User ID,Full Name,Age,Gender,Contact Number,Allergies,Medical Conditions,Profile Picture Path,Avatar Icon,Avatar Color,Is Current User,Reminder Type,Slot Rollup Enabled,Notification Icon Style,Weekend Days\n")
            csvBuilder.append(
                "${escapeCsv(user.userId)}," +
                "${escapeCsv(user.fullName)}," +
                "${user.age}," +
                "${user.gender}," +
                "${escapeCsv(user.contactNumber)}," +
                "${escapeCsv(user.allergies ?: "")}," +
                "${escapeCsv(user.medicalConditions ?: "")}," +
                "${escapeCsv(user.profilePicPath ?: "")}," +
                "${escapeCsv(user.avatarIcon ?: "")}," +
                "${escapeCsv(user.avatarColor ?: "")}," +
                "${user.isCurrentUser}," +
                "${user.reminderType.name}," +
                "${user.slotRollupEnabled}," +
                "${user.notificationIconStyle.name}," +
                "${user.weekendDays.name}\n\n"
            )

            // Medicines Section
            csvBuilder.append("MEDICINES\n")
            // Guard: Include Refill Threshold, Auto Deduct Stock, Is Archived, Custom Dosages, Days of Week/Month, Rolling Interval, Cyclical/PRN, Phases, Medication Form, Interval Minutes, and Weekend Times fields in CSV exports
            csvBuilder.append("Medicine ID,User ID,Medication Name,Dosage,Dosage Unit,Times Per Day,Frequency Pattern,Interval Hours,Interval Days,Interval Weeks,Rolling Interval,Days Per Week,Days Per Month,Selected Days Of Week,Selected Days Of Month,Scheduled Times,Pill Shape,Pill Color,Doctor Notes,Start Date,End Date,Duration Days,Stock,Refill Threshold,Auto Deduct Stock,Is Archived,Custom Dosages,Image URI,Reminder Type,Cycle Active Days,Cycle Rest Days,As-Needed Min Interval Hours,As-Needed Notify Eligible,Phases,Medication Form,Interval Minutes,Weekend Scheduled Times\n")
            val converters = com.example.dosezy.data.converters.Converters()
            medicines.forEach { medicine ->
                val scheduledTimesStr = medicine.scheduledTimes.joinToString(";") { it.toString() }
                val weekendTimesStr = medicine.weekendScheduledTimes?.joinToString(";") { it.toString() } ?: ""
                val customDosagesStr = medicine.customDosages?.entries?.joinToString(";") { "${it.key}:${it.value}" } ?: ""
                val selectedDaysOfWeekStr = medicine.frequency.selectedDaysOfWeek?.joinToString(";") ?: ""
                val selectedDaysOfMonthStr = medicine.frequency.selectedDaysOfMonth?.joinToString(";") ?: ""
                val phasesStr = converters.fromMedicationPhaseList(medicine.phases) ?: ""
                csvBuilder.append(
                    "${escapeCsv(medicine.medicineId)}," +
                    "${escapeCsv(medicine.userId)}," +
                    "${escapeCsv(medicine.medicationName)}," +
                    "${medicine.dosage}," +
                    "${medicine.dosageUnit}," +
                    "${medicine.timesPerDay}," +
                    "${medicine.frequency.pattern}," +
                    "${medicine.frequency.intervalHours ?: ""}," +
                    "${medicine.frequency.intervalDays ?: ""}," +
                    "${medicine.frequency.intervalWeeks ?: ""}," +
                    "${medicine.frequency.isRollingInterval}," +
                    "${medicine.frequency.daysPerWeek ?: ""}," +
                    "${medicine.frequency.daysPerMonth ?: ""}," +
                    "${escapeCsv(selectedDaysOfWeekStr)}," +
                    "${escapeCsv(selectedDaysOfMonthStr)}," +
                    "${escapeCsv(scheduledTimesStr)}," +
                    "${escapeCsv(medicine.pillShape.name)}," +
                    "${escapeCsv(medicine.pillColor)}," +
                    "${escapeCsv(medicine.notes ?: "")}," +
                    "${escapeCsv(medicine.startDate ?: "")}," +
                    "${escapeCsv(medicine.endDate ?: "")}," +
                    "${medicine.durationDays ?: ""}," +
                    "${medicine.currentStock?.let { com.example.dosezy.utils.DosageFormatUtils.formatStockQuantity(it) } ?: ""}," +
                    "${medicine.refillThreshold?.let { com.example.dosezy.utils.DosageFormatUtils.formatStockQuantity(it) } ?: ""}," +
                    "${medicine.autoDeductOnTake}," +
                    "${medicine.isArchived}," +
                    "${escapeCsv(customDosagesStr)}," +
                    "${escapeCsv(medicine.imageUri ?: "")}," +
                    "${medicine.reminderType?.name ?: ""}," +
                    "${medicine.frequency.cycleActiveDays ?: ""}," +
                    "${medicine.frequency.cycleRestDays ?: ""}," +
                    "${medicine.frequency.asNeededIntervalHours ?: ""}," +
                    "${medicine.frequency.asNeededNotifyEligible}," +
                    "${escapeCsv(phasesStr)}," +
                    "${medicine.medicationForm?.name ?: ""}," +
                    "${medicine.frequency.intervalMinutes ?: ""}," +
                    "${escapeCsv(weekendTimesStr)}\n"
                )
            }
            csvBuilder.append("\n")

            // Schedules Section
            csvBuilder.append("SCHEDULES\n")
            csvBuilder.append("Entry ID,User ID,Medicine ID,Scheduled DateTime,Status,Skip Reason,Taken At,Dosage,Dose Notes\n")
            schedules.forEach { schedule ->
                csvBuilder.append(
                    "${escapeCsv(schedule.entryId)}," +
                    "${escapeCsv(schedule.userId)}," +
                    "${escapeCsv(schedule.medicineId)}," +
                    "${escapeCsv(schedule.scheduledDateTime)}," +
                    "${schedule.status}," +
                    "${escapeCsv(schedule.skipReason ?: "")}," +
                    "${escapeCsv(schedule.takenAt ?: "")}," +
                    "${schedule.dosage ?: ""}," +
                    "${escapeCsv(schedule.doseNotes ?: "")}\n"
                )
            }

            return csvBuilder.toString()
        }
    }

    suspend fun saveExportToFile(content: String, fileName: String): File {
        return withContext(Dispatchers.IO) {
            // Guard: Use getExportDirectory() fallback to filesDir when externalFilesDir is null/unmounted to prevent NPE
            val file = File(getExportDirectory(), fileName)
            file.writeText(content)
            file
        }
    }

    suspend fun getExportDirectory(): File {
        return withContext(Dispatchers.IO) {
            // Guard: Prefer internal cache directory for exports to prevent cleartext PHI exposure over USB MTP (#HIPAA, #GDPR)
            val dir = File(context.cacheDir, "exports")
            if (!dir.exists()) {
                dir.mkdirs()
            }
            dir
        }
    }

    fun shareFile(file: File) {
        val uri = androidx.core.content.FileProvider.getUriForFile(
            context,
            "${context.packageName}.provider",
            file
        )

        val shareIntent = Intent().apply {
            action = Intent.ACTION_SEND
            putExtra(Intent.EXTRA_STREAM, uri)
            type = when (file.extension) {
                "csv" -> "text/csv"
                "json" -> "application/json"
                "pdf" -> "application/pdf"
                "zip" -> "application/zip"
                else -> "*/*"
            }
            clipData = android.content.ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val chooserIntent = Intent.createChooser(shareIntent, context.getString(com.example.dosezy.R.string.export_share_file)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        // Guard: Prevent ActivityNotFoundException crashes on stripped ROMs/work profiles lacking share handlers
        try {
            context.startActivity(chooserIntent)
        } catch (e: Exception) {
            android.widget.Toast.makeText(
                context,
                context.getString(com.example.dosezy.R.string.err_share_failed, e.message ?: ""),
                android.widget.Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun generatePharmacyOrderText(
        user: User,
        medicines: List<Medicine>,
        supplyDays: Int = 30,
        customQuantities: Map<String, Int> = emptyMap(),
        includeStock: Boolean = false,
        includeDosage: Boolean = true
    ): String {
        return generateConsolidatedPharmacyOrderText(
            profilesWithMedicines = listOf(user to medicines),
            supplyDays = supplyDays,
            customQuantities = customQuantities,
            includeStock = includeStock,
            includeDosage = includeDosage
        )
    }

    // Guard: Intentionally format pharmacy orders using the passed context (representing the active ordering user or caregiver) so refill order text remains in the active user's and local pharmacy's expected language without switching per-profile in multi-user orders
    fun generateConsolidatedPharmacyOrderText(
        profilesWithMedicines: List<Pair<User, List<Medicine>>>,
        supplyDays: Int = 30,
        customQuantities: Map<String, Int> = emptyMap(),
        includeStock: Boolean = false,
        includeDosage: Boolean = true
    ): String {
        val dateFormatter = java.time.format.DateTimeFormatter.ofPattern("dd MMM yyyy")
        val dateStr = java.time.LocalDate.now().format(dateFormatter)

        val sb = StringBuilder()
        sb.append(context.getString(com.example.dosezy.R.string.pharmacy_order_header_title)).append("\n")

        val isMultiProfile = profilesWithMedicines.size > 1

        if (!isMultiProfile && profilesWithMedicines.isNotEmpty()) {
            val singleUser = profilesWithMedicines.first().first
            sb.append(context.getString(com.example.dosezy.R.string.pharmacy_order_patient_header, singleUser.fullName)).append("\n")
        }
        sb.append(context.getString(com.example.dosezy.R.string.pharmacy_order_date_header, dateStr)).append("\n\n")
        // Guard: Coerce supplyDays to at least 1 day to prevent 0 or negative supply header text in pharmacy orders (#BUG-PHARMACY-ORDER-BOUNDS)
        val safeSupplyDays = supplyDays.coerceAtLeast(1)
        sb.append("*").append(context.getString(com.example.dosezy.R.string.pharmacy_order_supply_header, safeSupplyDays)).append("*\n\n")

        profilesWithMedicines.forEach { (profileUser, profileMeds) ->
            if (profileMeds.isEmpty()) return@forEach

            if (isMultiProfile) {
                sb.append("👤 *${profileUser.fullName}:*\n")
            }

            val profileLocale = com.example.dosezy.utils.LocaleHelper.getLocale(profileUser.language, context)
            val profileWeekendDays = com.example.dosezy.utils.TimeFormatUtils.resolveWeekendDayOfWeeks(
                profileUser.weekendDays,
                profileLocale
            )

            profileMeds.forEachIndexed { index, med ->
                // Guard: Coerce custom refill quantities to non-negative to prevent ordering negative units (#BUG-PHARMACY-ORDER-BOUNDS)
                val totalNeeded = customQuantities[med.medicineId]?.coerceAtLeast(0)
                    ?: med.calculateRefillQuantity(safeSupplyDays, profileWeekendDays)

                // Guard: Resolve active phase dosage on today's date so multi-phase titles do not display stale Phase-1 strength (#132)
                val today = java.time.LocalDate.now()
                val titleDosage = med.resolveDisplayPhase(today)?.dosage ?: med.dosage
                val showDosageInTitle = includeDosage && when (med.dosageUnit) {
                    com.example.dosezy.data.model.DosageUnit.MG,
                    com.example.dosezy.data.model.DosageUnit.MCG,
                    com.example.dosezy.data.model.DosageUnit.G,
                    com.example.dosezy.data.model.DosageUnit.IU,
                    com.example.dosezy.data.model.DosageUnit.ML,
                    com.example.dosezy.data.model.DosageUnit.MEQ -> titleDosage > 0
                    com.example.dosezy.data.model.DosageUnit.NONE -> false
                    else -> titleDosage > 0
                }
                // Guard: Format dosage using DosageFormatUtils to preserve vulgar fractions for discrete units and clean decimals (#123)
                val dosageDisplay = if (titleDosage > 0 && med.dosageUnit != com.example.dosezy.data.model.DosageUnit.NONE) {
                    com.example.dosezy.utils.DosageFormatUtils.formatDosageAmount(titleDosage, med.dosageUnit)
                } else ""
                // Guard: Singularize fractional dosages (<= 1.0) in pharmacy order exports (e.g. "0.5 spray")
                val strengthUnitStr = med.dosageUnit.getLocalizedName(context, isPlural = titleDosage > 1.0)
                val formStr = med.medicationForm?.getLocalizedName(context).orEmpty()
                val titleMeta = com.example.dosezy.utils.DosageFormatUtils.formatDosageWithForm(
                    dosageDisplay = if (showDosageInTitle && dosageDisplay.isNotBlank()) "$dosageDisplay $strengthUnitStr" else "",
                    formName = formStr.takeIf { it.isNotBlank() }
                )

                // Guard: Format order unit via DosageFormatUtils to accurately show countable units instead of chemical strengths (#129)
                val orderUnitStr = com.example.dosezy.utils.DosageFormatUtils.formatOrderUnit(
                    context = context,
                    unit = med.dosageUnit,
                    shape = med.pillShape,
                    quantity = totalNeeded
                )

                sb.append("${index + 1}. *${med.medicationName}*")
                if (titleMeta.isNotBlank()) {
                    sb.append(" ($titleMeta)")
                }
                sb.append("\n")
                sb.append("   • ").append(context.getString(com.example.dosezy.R.string.pharmacy_order_qty_needed, totalNeeded, orderUnitStr)).append("\n")

                if (includeStock && med.currentStock != null) {
                    // Guard: Use formatStockUnit to display countable units (or bottles) for current stock instead of chemical strengths (#129)
                    val stockUnitStr = com.example.dosezy.utils.DosageFormatUtils.formatStockUnit(
                        context = context,
                        unit = med.dosageUnit,
                        shape = med.pillShape,
                        quantity = med.currentStock
                    )
                    val formattedStock = com.example.dosezy.utils.DosageFormatUtils.formatStockQuantity(med.currentStock)
                    sb.append("   • ").append(context.getString(com.example.dosezy.R.string.pharmacy_order_current_stock, formattedStock, stockUnitStr)).append("\n")
                }
                sb.append("\n")
            }
        }

        val footerConfirm = context.getString(com.example.dosezy.R.string.pharmacy_order_footer_confirm)
        val formattedConfirm = footerConfirm.lines().filter { it.isNotBlank() }.joinToString("\n") { "_${it.trim()}_" }
        sb.append(formattedConfirm).append("\n\n")

        val brandText = context.getString(com.example.dosezy.R.string.pharmacy_order_footer_brand)
        val formattedBrand = brandText.lines().filter { it.isNotBlank() }.joinToString("\n") { "_${it.trim()}_" }
        sb.append(formattedBrand)

        return sb.toString()
    }

    fun shareText(text: String, title: String? = null) {
        val shareTitle = title ?: context.getString(com.example.dosezy.R.string.pharmacy_order_title)
        val shareIntent = Intent().apply {
            action = Intent.ACTION_SEND
            putExtra(Intent.EXTRA_TEXT, text)
            type = "text/plain"
        }
        val chooserIntent = Intent.createChooser(shareIntent, shareTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        // Guard: Prevent ActivityNotFoundException crashes when no share target can handle plain text
        try {
            context.startActivity(chooserIntent)
        } catch (e: Exception) {
            android.widget.Toast.makeText(
                context,
                context.getString(com.example.dosezy.R.string.err_share_failed, e.message ?: ""),
                android.widget.Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun copyToClipboard(text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = android.content.ClipData.newPlainText(context.getString(com.example.dosezy.R.string.pharmacy_order_title), text)
        clipboard.setPrimaryClip(clip)
        // Guard: Android 13+ (API 33+) provides system-level clipboard UI confirmation; suppress redundant Toast to prevent duplicate notifications
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            android.widget.Toast.makeText(
                context,
                context.getString(com.example.dosezy.R.string.pharmacy_order_copied),
                android.widget.Toast.LENGTH_SHORT
            ).show()
        }
    }
}
