package com.example.dosezy.data.export

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.room.withTransaction
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.model.*
import com.example.dosezy.data.repository.MedicineOrderPreferences
import com.example.dosezy.data.repository.ScheduleRepository
import com.example.dosezy.utils.SoundUtils
import com.google.gson.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupResult(
    val success: Boolean,
    val profilesRestored: Int = 0,
    val medicinesRestored: Int = 0,
    val schedulesRestored: Int = 0,
    val message: String = "",
    val primaryRestoredUserId: String? = null
)

enum class ConflictStrategy {
    CREATE_NEW,   // Create alongside as new profile (e.g. "John Doe (Imported)")
    MERGE,        // Merge medicines & dose logs under existing profile
    OVERWRITE,    // Overwrite existing profile completely
    SKIP          // Skip importing this profile
}

data class ImportableProfileSummary(
    val originalUserId: String,
    val name: String,
    val age: Int,
    val gender: String,
    val medicineCount: Int,
    val scheduleCount: Int,
    val avatarTempPath: String?,
    val isConflict: Boolean,
    val existingLocalUserId: String?,
    val profileFolder: File,
    val avatarIcon: String? = null,
    val avatarColor: String? = null
)

data class ZipInspectionResult(
    val success: Boolean,
    val tempDir: File? = null,
    val exportedAt: String = "",
    val profiles: List<ImportableProfileSummary> = emptyList(),
    val message: String = ""
)

data class ProfileImportDecision(
    val summary: ImportableProfileSummary,
    val isSelected: Boolean = true,
    val conflictStrategy: ConflictStrategy = ConflictStrategy.CREATE_NEW
)

class BackupRestoreManager(
    private val context: Context,
    private val database: DosezyDatabase,
    private val scheduleRepository: ScheduleRepository
) {

    private val gson: Gson = GsonBuilder()
        .registerTypeAdapter(LocalDateTime::class.java, JsonDeserializer { json, _, _ ->
            try { LocalDateTime.parse(json.asString) } catch (_: Exception) { null }
        })
        .registerTypeAdapter(LocalDateTime::class.java, JsonSerializer<LocalDateTime> { src, _, _ ->
            JsonPrimitive(src.toString())
        })
        .registerTypeAdapter(LocalDate::class.java, JsonDeserializer { json, _, _ ->
            try {
                val str = json.asString.trim()
                str.toLongOrNull()?.let { millis ->
                    java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneOffset.UTC).toLocalDate()
                } ?: LocalDate.parse(str)
            } catch (_: Exception) { null }
        })
        .registerTypeAdapter(LocalDate::class.java, JsonSerializer<LocalDate> { src, _, _ ->
            JsonPrimitive(src.toString())
        })
        .registerTypeAdapter(LocalTime::class.java, JsonDeserializer { json, _, _ ->
            try { LocalTime.parse(json.asString) } catch (_: Exception) { null }
        })
        .registerTypeAdapter(LocalTime::class.java, JsonSerializer<LocalTime> { src, _, _ ->
            JsonPrimitive(src.toString())
        })
        .create()

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun createFullBackupZip(): File = withContext(Dispatchers.IO) {
        val timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
        // Guard: Store unencrypted patient backup ZIPs in private internal cache instead of shared external storage to prevent cleartext PHI exposure over USB MTP
        val exportDir = File(context.cacheDir, "backups").apply { mkdirs() }
        exportDir.listFiles { f -> f.isFile && f.name.startsWith("dosezy_backup_") && f.name.endsWith(".zip") }
            ?.forEach { oldZip -> runCatching { oldZip.delete() } }
        val zipFile = File(exportDir, "dosezy_backup_v${com.example.dosezy.BuildConfig.VERSION_NAME}_$timestamp.zip")

        val users = database.userDao().getAllUsersDirect()
        val profileIds = users.map { it.userId }

        ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zos ->
            // 1. Write Manifest
            val manifestJson = JSONObject().apply {
                put("manifestVersion", 1)
                put("appVersion", com.example.dosezy.BuildConfig.VERSION_NAME)
                put("versionCode", com.example.dosezy.BuildConfig.VERSION_CODE)
                put("exportedAt", LocalDateTime.now().toString())
                put("profileCount", users.size)
                put("profileIds", JSONArray(profileIds))
            }.toString(2)

            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(manifestJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            // 2. Write Profiles Data & Assets
            for (user in users) {
                val profileDir = "profiles/${user.userId}"

                // profile.json
                zos.putNextEntry(ZipEntry("$profileDir/profile.json"))
                zos.write(gson.toJson(user).toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                // Avatar image asset if available
                // Guard: Remove file:// URI prefix from profilePicPath so File(cleanPath).exists() accurately resolves avatar files and avoids silently omitting avatars from backups
                user.profilePicPath?.let { picPath ->
                    val cleanPath = picPath.removePrefix("file://")
                    val picFile = File(cleanPath)
                    if (picFile.exists()) {
                        zos.putNextEntry(ZipEntry("$profileDir/avatar.jpg"))
                        picFile.inputStream().use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }

                // Custom alarm sound asset if available
                // Guard: Package custom alarm sound file into backup zip so custom ringtone audio is preserved across device migration
                user.customAlarmSoundPath?.let { soundPath ->
                    val cleanPath = soundPath.removePrefix("file://")
                    val soundFile = File(cleanPath)
                    if (soundFile.exists()) {
                        val ext = soundFile.extension.ifEmpty { "mp3" }
                        zos.putNextEntry(ZipEntry("$profileDir/custom_alarm.$ext"))
                        soundFile.inputStream().use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }

                // medicines.json
                val medicines = database.medicineDao().getMedicinesByUserDirect(user.userId)
                zos.putNextEntry(ZipEntry("$profileDir/medicines.json"))
                zos.write(gson.toJson(medicines).toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                // Medicine image assets
                for (med in medicines) {
                    med.imageUri?.let { uriStr ->
                        val cleanPath = uriStr.removePrefix("file://")
                        val imgFile = File(cleanPath)
                        if (imgFile.exists()) {
                            zos.putNextEntry(ZipEntry("$profileDir/assets/${med.medicineId}.jpg"))
                            imgFile.inputStream().use { it.copyTo(zos) }
                            zos.closeEntry()
                        }
                    }
                }

                // schedules.json
                val schedules = database.scheduleDao().getAllScheduleEntries(user.userId)
                zos.putNextEntry(ZipEntry("$profileDir/schedules.json"))
                zos.write(gson.toJson(schedules).toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                // emergency_contacts.json (per-profile)
                val emPrefs = context.getSharedPreferences("emergency_contacts", Context.MODE_PRIVATE)
                // Guard: Fallback to contacts_json and contacts_json_default for active user if namespaced key is absent to preserve emergency contacts in backups
                val emContacts = emPrefs.getString("contacts_json_${user.userId}", null)
                    ?: if (user.isCurrentUser) {
                        (emPrefs.getString("contacts_json", null) ?: emPrefs.getString("contacts_json_default", null))?.also {
                            emPrefs.edit().putString("contacts_json_${user.userId}", it).apply()
                        }
                    } else null
                if (!emContacts.isNullOrEmpty()) {
                    zos.putNextEntry(ZipEntry("$profileDir/emergency_contacts.json"))
                    zos.write(emContacts.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }

                // Guard: Export per-profile emergency country selection to preserve emergency dialing preferences across restore
                val countryPrefs = context.getSharedPreferences("emergency_prefs", Context.MODE_PRIVATE)
                val countryCode = countryPrefs.getString("selected_country_code_${user.userId}", null)
                    ?: if (user.isCurrentUser) countryPrefs.getString("selected_country_code", null) else null
                if (!countryCode.isNullOrEmpty()) {
                    zos.putNextEntry(ZipEntry("$profileDir/emergency_country.txt"))
                    zos.write(countryCode.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }

                // Guard: Export per-profile medicine sorting mode and custom sequence so user-defined roster order persists across restore (#BUG-RESTORE-CUSTOM-ORDER)
                val orderConfigJson = MedicineOrderPreferences.exportUserOrderConfig(context, user.userId)
                if (!orderConfigJson.isNullOrEmpty()) {
                    zos.putNextEntry(ZipEntry("$profileDir/medicine_order.json"))
                    zos.write(orderConfigJson.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
            }

            // 3. Export Household Shared Stocks (#161)
            val sharedStocks = database.sharedStockDao().getAllSharedStocksDirect()
            if (sharedStocks.isNotEmpty()) {
                zos.putNextEntry(ZipEntry("shared_stocks.json"))
                zos.write(gson.toJson(sharedStocks).toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }

        return@withContext zipFile
    }

    suspend fun inspectBackupZip(uri: Uri): ZipInspectionResult = withContext(Dispatchers.IO) {
        var tempDir: File? = null
        try {
            val inputStream = context.contentResolver.openInputStream(uri)
                ?: return@withContext ZipInspectionResult(false, message = "Could not open backup file.")

            val inspectDir = File(context.cacheDir, "dosezy_inspect_${System.currentTimeMillis()}")
            inspectDir.mkdirs()
            tempDir = inspectDir

            // Guard: Android 7.0/7.1 (API 24/25) lacks File.toPath(); use canonicalPath to prevent crash and Zip Slip vulnerabilities
            val canonicalTempDir = inspectDir.canonicalPath
            ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val entryName = entry.name
                    if (entryName.contains("..") || entryName.startsWith("/") || entryName.startsWith("\\")) {
                        throw SecurityException("Invalid backup archive: path traversal detected for entry '$entryName'.")
                    }

                    val destFile = File(tempDir, entryName)
                    val canonicalDest = destFile.canonicalPath
                    if (!canonicalDest.startsWith(canonicalTempDir + File.separator) && canonicalDest != canonicalTempDir) {
                        throw SecurityException("Invalid backup archive: path traversal detected for entry '$entryName'.")
                    }
                    if (entry.isDirectory) {
                        destFile.mkdirs()
                    } else {
                        destFile.parentFile?.mkdirs()
                        FileOutputStream(destFile).use { fos -> zis.copyTo(fos) }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            val manifestFile = File(tempDir, "manifest.json")
            if (!manifestFile.exists()) {
                tempDir.deleteRecursively()
                return@withContext ZipInspectionResult(false, message = "Invalid backup file: manifest.json missing.")
            }

            val profilesDir = File(tempDir, "profiles")
            if (!profilesDir.exists() || !profilesDir.isDirectory) {
                tempDir.deleteRecursively()
                return@withContext ZipInspectionResult(false, message = "Invalid backup file: profiles folder missing.")
            }

            val localUsers = database.userDao().getAllUsersDirect()
            val profileFolders = profilesDir.listFiles { f -> f.isDirectory } ?: emptyArray()
            val summaries = mutableListOf<ImportableProfileSummary>()

            for (pDir in profileFolders) {
                val profileJsonFile = File(pDir, "profile.json")
                if (!profileJsonFile.exists()) continue

                // Guard: Defensively parse individual profile JSON to prevent a single corrupt profile folder from crashing inspection for remaining valid profiles
                val user = try {
                    parseUserFromJson(profileJsonFile.readText(Charsets.UTF_8))
                } catch (_: Exception) {
                    continue
                }
                val medicinesFile = File(pDir, "medicines.json")
                val medicines = if (medicinesFile.exists()) parseMedicinesFromJson(medicinesFile.readText(Charsets.UTF_8)) else emptyList()

                val schedulesFile = File(pDir, "schedules.json")
                val schedules = if (schedulesFile.exists()) parseSchedulesFromJson(schedulesFile.readText(Charsets.UTF_8)) else emptyList()

                val avatarFile = File(pDir, "avatar.jpg")
                val avatarPath = if (avatarFile.exists()) avatarFile.absolutePath else null

                // Check for name or ID conflict
                val matchingLocalUser = localUsers.firstOrNull { 
                    it.userId == user.userId || it.fullName.trim().equals(user.fullName.trim(), ignoreCase = true)
                }

                summaries.add(
                    ImportableProfileSummary(
                        originalUserId = user.userId,
                        name = user.fullName,
                        age = user.age,
                        gender = user.gender.name,
                        medicineCount = medicines.size,
                        scheduleCount = schedules.size,
                        avatarTempPath = avatarPath,
                        isConflict = matchingLocalUser != null,
                        existingLocalUserId = matchingLocalUser?.userId,
                        profileFolder = pDir,
                        avatarIcon = user.avatarIcon,
                        avatarColor = user.avatarColor
                    )
                )
            }

            val exportedAtStr = try {
                val manifestObj = JsonParser.parseString(manifestFile.readText(Charsets.UTF_8)).asJsonObject
                manifestObj.get("exportedAt")?.asString ?: ""
            } catch (_: Exception) { "" }

            return@withContext ZipInspectionResult(
                success = true,
                tempDir = tempDir,
                exportedAt = exportedAtStr,
                profiles = summaries
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            // Guard: Clean up temporary extraction folder on corrupt or interrupted backup inspection to prevent disk cache leakage
            try { tempDir?.deleteRecursively() } catch (_: Exception) {}
            return@withContext ZipInspectionResult(false, message = "Inspection failed: ${e.localizedMessage}")
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun executeSelectiveRestore(
        tempDir: File,
        decisions: List<ProfileImportDecision>
    ): BackupResult = withContext(Dispatchers.IO) {
        val allStagedNewFiles = mutableListOf<File>()
        try {
            var totalProfiles = 0
            var totalMedicines = 0
            var totalSchedules = 0
            var firstRestoredUserId: String? = null
            val postCommitAlarmCancelOps = mutableListOf<() -> Unit>()
            val postCommitFileCleanupOps = mutableListOf<() -> Unit>()
            val postCommitRescheduleUserIds = linkedSetOf<String>()
            val postCommitPrefsOps = mutableListOf<() -> Unit>()

            // Guard: Wrap all selected profiles' DB writes inside one atomic Room transaction; defer alarms, prefs, and old-asset deletion until commit (#BUG-MULTI-PROFILE-RESTORE-ATOMICITY)
            database.withTransaction {
                // Guard: Handle SharedStock pools per conflict strategy (isolate CREATE_NEW conflicts, preserve live pools on MERGE, sync linked profiles on OVERWRITE) (#161)
                val sharedStocksFile = File(tempDir, "shared_stocks.json")
                val importedSharedStocksById = if (sharedStocksFile.exists()) {
                    parseSharedStocksFromJson(sharedStocksFile.readText(Charsets.UTF_8)).associateBy { it.sharedStockId }
                } else emptyMap()
                val existingLocalSharedStocks = database.sharedStockDao().getAllSharedStocksDirect()
                    .associateBy { it.sharedStockId }
                val validSharedStocksById = existingLocalSharedStocks.toMutableMap()
                val remappedCreateNewSharedStocks = mutableMapOf<String, SharedStock>()
                val overwrittenUserIds = decisions
                    .filter { it.isSelected && it.conflictStrategy == ConflictStrategy.OVERWRITE }
                    .mapNotNull { it.summary.existingLocalUserId }
                    .toSet()
                val replacedOverwriteSharedStockIds = linkedSetOf<String>()

                suspend fun resolveSharedStockForMedicine(
                    rawSharedStockId: String?,
                    strategy: ConflictStrategy,
                    @Suppress("UNUSED_PARAMETER") isConflict: Boolean
                ): SharedStock? {
                    if (rawSharedStockId.isNullOrBlank()) return null
                    val imported = importedSharedStocksById[rawSharedStockId]
                    val existingLocal = existingLocalSharedStocks[rawSharedStockId]
                    val currentPool = validSharedStocksById[rawSharedStockId]
                    return when (strategy) {
                        ConflictStrategy.CREATE_NEW -> {
                            // Guard: Remap CREATE_NEW pools whenever a non-overwritten local household owns rawSharedStockId, keeping conflicting and non-conflicting sibling profiles unified
                            if (existingLocal != null && existingLocal.createdByUserId !in overwrittenUserIds) {
                                remappedCreateNewSharedStocks.getOrPut(rawSharedStockId) {
                                    val newId = UUID.randomUUID().toString()
                                    val cloned = (imported ?: existingLocal).copy(sharedStockId = newId)
                                    database.sharedStockDao().insertSharedStock(cloned)
                                    validSharedStocksById[newId] = cloned
                                    cloned
                                }
                            } else if (currentPool != null) {
                                // Guard: Prefer live validSharedStocksById entry so sibling profiles see post-OVERWRITE stock counts rather than stale pre-loop snapshot
                                currentPool
                            } else if (imported != null) {
                                validSharedStocksById[rawSharedStockId] ?: imported.also {
                                    database.sharedStockDao().insertSharedStock(it)
                                    validSharedStocksById[rawSharedStockId] = it
                                }
                            } else null
                        }
                        ConflictStrategy.OVERWRITE -> {
                            if (imported != null) {
                                database.sharedStockDao().insertSharedStock(imported)
                                validSharedStocksById[rawSharedStockId] = imported
                                // Guard: Sync any sibling local profiles pointing to the overwritten SharedStock pool so counts never diverge
                                database.medicineDao().syncLinkedSharedStockValues(imported.sharedStockId, imported.currentStock, imported.refillThreshold)
                                imported
                            } else currentPool
                        }
                        ConflictStrategy.MERGE -> {
                            // Guard: In MERGE mode read live validSharedStocksById (which reflects earlier OVERWRITE updates) before inserting imported pools
                            currentPool ?: imported?.also {
                                database.sharedStockDao().insertSharedStock(it)
                                validSharedStocksById[rawSharedStockId] = it
                            }
                        }
                        ConflictStrategy.SKIP -> null
                    }
                }

                for (decision in decisions) {
                    if (!decision.isSelected || decision.conflictStrategy == ConflictStrategy.SKIP) {
                        continue
                    }

                    val pDir = decision.summary.profileFolder
                    val profileJsonFile = File(pDir, "profile.json")
                    if (!profileJsonFile.exists()) continue

                    // Guard: Defensively parse profile JSON to prevent corrupted profile folder from crashing selective restore batch
                    val originalUser = try {
                        parseUserFromJson(profileJsonFile.readText(Charsets.UTF_8))
                    } catch (_: Exception) {
                        continue
                    }
                    val medicines = if (File(pDir, "medicines.json").exists()) {
                        parseMedicinesFromJson(File(pDir, "medicines.json").readText(Charsets.UTF_8))
                    } else emptyList()
                    val schedules = if (File(pDir, "schedules.json").exists()) {
                        parseSchedulesFromJson(File(pDir, "schedules.json").readText(Charsets.UTF_8))
                    } else emptyList()

                    when (decision.conflictStrategy) {
                        ConflictStrategy.CREATE_NEW -> {
                            val newUserId = UUID.randomUUID().toString()
                            val newName = if (decision.summary.isConflict) "${originalUser.fullName} (Imported)" else originalUser.fullName

                            val avatarFile = File(pDir, "avatar.jpg")
                            val finalPicPath = if (avatarFile.exists()) {
                                val userAssetsDir = File(context.filesDir, "profiles/$newUserId")
                                userAssetsDir.mkdirs()
                                val targetAvatar = File(userAssetsDir, "avatar.jpg")
                                avatarFile.copyTo(targetAvatar, overwrite = true)
                                allStagedNewFiles.add(targetAvatar)
                                targetAvatar.absolutePath
                            } else null

                            val soundAssetFile = pDir.listFiles { f -> f.isFile && f.name.startsWith("custom_alarm.") }?.firstOrNull()
                            // Guard: Unpack custom alarm sound into internal storage and update path, or fallback to SYSTEM_DEFAULT if asset is missing
                            val finalSoundPath = if (soundAssetFile != null && soundAssetFile.exists()) {
                                val soundDir = File(context.filesDir, "custom_sounds")
                                soundDir.mkdirs()
                                val ext = soundAssetFile.extension.ifEmpty { "mp3" }
                                val targetSound = File(soundDir, "custom_alarm_${System.currentTimeMillis()}_${newUserId.take(8)}.$ext")
                                soundAssetFile.copyTo(targetSound, overwrite = true)
                                allStagedNewFiles.add(targetSound)
                                targetSound.absolutePath
                            } else null

                            val resolvedAlarmSound = if (finalSoundPath != null) {
                                originalUser.alarmSound
                            } else if (originalUser.alarmSound == AlarmSound.CUSTOM) {
                                AlarmSound.SYSTEM_DEFAULT
                            } else {
                                originalUser.alarmSound
                            }

                            val existingUsers = database.userDao().getAllUsersDirect()
                            // Guard: Promote first restored user if no existing local profile is currently active to prevent leaving app with 0 active users
                            val shouldBeCurrent = existingUsers.none { it.isCurrentUser } && totalProfiles == 0
                            val newUser = originalUser.copy(
                                userId = newUserId,
                                fullName = newName,
                                profilePicPath = finalPicPath,
                                customAlarmSoundPath = finalSoundPath,
                                alarmSound = resolvedAlarmSound,
                                isCurrentUser = shouldBeCurrent
                            )

                            val medIdMap = mutableMapOf<String, String>()
                            val newMedicines = mutableListOf<Medicine>()
                            for (med in medicines) {
                                val newMedId = UUID.randomUUID().toString()
                                medIdMap[med.medicineId] = newMedId

                                val medAssetFile = File(pDir, "assets/${med.medicineId}.jpg")
                                val finalImageUri = if (medAssetFile.exists()) {
                                    val medAssetsDir = File(context.filesDir, "medicines/$newMedId")
                                    medAssetsDir.mkdirs()
                                    val targetMedAsset = File(medAssetsDir, "image.jpg")
                                    medAssetFile.copyTo(targetMedAsset, overwrite = true)
                                    allStagedNewFiles.add(targetMedAsset)
                                    targetMedAsset.absolutePath
                                } else null

                                val linkedShared = resolveSharedStockForMedicine(med.sharedStockId, ConflictStrategy.CREATE_NEW, decision.summary.isConflict)
                                val newMed = med.copy(
                                    medicineId = newMedId,
                                    userId = newUserId,
                                    imageUri = finalImageUri,
                                    // Guard: Nullify missing sharedStockId or sync live pool counts to prevent ForeignKey violation on partial/legacy backups (#161)
                                    sharedStockId = linkedShared?.sharedStockId,
                                    currentStock = if (linkedShared != null) linkedShared.currentStock else med.currentStock,
                                    refillThreshold = if (linkedShared != null) linkedShared.refillThreshold else med.refillThreshold
                                )
                                newMedicines.add(newMed)
                            }

                            val newSchedules = schedules.mapNotNull { sch ->
                                val newMedId = medIdMap[sch.medicineId] ?: return@mapNotNull null
                                sch.copy(
                                    entryId = createRestoredEntryId(newMedId, sch.entryId, sch.scheduledDateTime),
                                    userId = newUserId,
                                    medicineId = newMedId
                                )
                            }

                            database.userDao().insertUser(newUser)
                            for (med in newMedicines) {
                                database.medicineDao().insertMedicine(med)
                            }
                            if (newSchedules.isNotEmpty()) {
                                database.scheduleDao().insertScheduleEntries(newSchedules)
                            }

                            if (firstRestoredUserId == null) firstRestoredUserId = newUserId
                            totalProfiles++
                            totalMedicines += newMedicines.size
                            totalSchedules += newSchedules.size
                            postCommitRescheduleUserIds.add(newUserId)

                            postCommitPrefsOps.add {
                                val emFile = File(pDir, "emergency_contacts.json")
                                if (emFile.exists()) {
                                    val emJson = emFile.readText(Charsets.UTF_8)
                                    if (emJson.isNotBlank()) {
                                        val emPrefs = context.getSharedPreferences("emergency_contacts", Context.MODE_PRIVATE)
                                        emPrefs.edit().putString("contacts_json_$newUserId", emJson).apply()
                                    }
                                }

                                // Guard: Restore per-profile emergency country selection for newly created profile
                                val countryFile = File(pDir, "emergency_country.txt")
                                if (countryFile.exists()) {
                                    val cCode = countryFile.readText(Charsets.UTF_8).trim()
                                    if (cCode.isNotBlank()) {
                                        val emergencyPrefs = context.getSharedPreferences("emergency_prefs", Context.MODE_PRIVATE)
                                        emergencyPrefs.edit().putString("selected_country_code_$newUserId", cCode).apply()
                                    }
                                }

                                // Guard: Restore medicine sorting mode and remap custom order IDs for newly created profile (#BUG-RESTORE-CUSTOM-ORDER)
                                val orderFile = File(pDir, "medicine_order.json")
                                if (orderFile.exists()) {
                                    val orderJson = orderFile.readText(Charsets.UTF_8).trim()
                                    if (orderJson.isNotBlank()) {
                                        MedicineOrderPreferences.restoreUserOrderConfig(context, newUserId, orderJson, medIdMap)
                                    }
                                }
                                syncRestoredUserPrefs(context, newUser)
                            }
                        }

                        ConflictStrategy.OVERWRITE -> {
                            val targetUserId = decision.summary.existingLocalUserId ?: originalUser.userId

                            // Capture prior schedules and medicines before mutation so alarm cancellation only runs AFTER transaction commit (preserving existing alarms on rollback)
                            val existingSchedulesBefore = scheduleRepository.getSchedulesByUserSync(targetUserId)
                            val existingLocalMeds = database.medicineDao().getMedicinesByUserDirect(targetUserId)

                            val localUsers = database.userDao().getAllUsersDirect()
                            val existingLocalUser = localUsers.firstOrNull { it.userId == targetUserId }
                            // Guard: Preserve existing local user's active status, or promote only if no local profile is currently active and this is the first restored profile, preventing duplicate active users
                            val shouldBeCurrent = existingLocalUser?.isCurrentUser ?: (localUsers.none { it.isCurrentUser } && totalProfiles == 0)

                            val avatarFile = File(pDir, "avatar.jpg")
                            val oldAvatarBackupPath = existingLocalUser?.profilePicPath?.removePrefix("file://")?.takeIf { File(it).exists() }
                            // Guard: Stage incoming avatar to a unique path before Room transaction; never retain stale local photo when backup intentionally omitted profilePicPath (e.g. switched to emoji/preset avatar)
                            val finalPicPath = if (avatarFile.exists()) {
                                val userAssetsDir = File(context.filesDir, "profiles/$targetUserId")
                                userAssetsDir.mkdirs()
                                val targetAvatar = File(userAssetsDir, "avatar_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.jpg")
                                avatarFile.copyTo(targetAvatar, overwrite = true)
                                allStagedNewFiles.add(targetAvatar)
                                targetAvatar.absolutePath
                            } else if (!originalUser.profilePicPath.isNullOrBlank()) {
                                oldAvatarBackupPath
                            } else {
                                null
                            }

                            val soundAssetFile = pDir.listFiles { f -> f.isFile && f.name.startsWith("custom_alarm.") }?.firstOrNull()
                            // Guard: Stage backup custom alarm sound without retaining stale local custom audio when backup intentionally switched to a built-in ringtone
                            val finalSoundPath = if (soundAssetFile != null && soundAssetFile.exists()) {
                                val soundDir = File(context.filesDir, "custom_sounds")
                                soundDir.mkdirs()
                                val ext = soundAssetFile.extension.ifEmpty { "mp3" }
                                val targetSound = File(soundDir, "custom_alarm_${System.currentTimeMillis()}_${targetUserId.take(8)}.$ext")
                                soundAssetFile.copyTo(targetSound, overwrite = true)
                                allStagedNewFiles.add(targetSound)
                                targetSound.absolutePath
                            } else if (originalUser.alarmSound == AlarmSound.CUSTOM && !originalUser.customAlarmSoundPath.isNullOrBlank()) {
                                existingLocalUser?.customAlarmSoundPath?.takeIf { File(it.removePrefix("file://")).exists() }
                            } else {
                                null
                            }

                            val resolvedAlarmSound = if (finalSoundPath != null) {
                                originalUser.alarmSound
                            } else if (originalUser.alarmSound == AlarmSound.CUSTOM) {
                                AlarmSound.SYSTEM_DEFAULT
                            } else {
                                originalUser.alarmSound
                            }

                            val restoredUser = originalUser.copy(
                                userId = targetUserId,
                                profilePicPath = finalPicPath,
                                customAlarmSoundPath = finalSoundPath,
                                alarmSound = resolvedAlarmSound,
                                isCurrentUser = shouldBeCurrent
                            )

                            val medIdMap = mutableMapOf<String, String>()
                            val restoredMedicines = mutableListOf<Medicine>()
                            for (med in medicines) {
                                // Guard: Generate new unique medicineId in OVERWRITE to prevent ID collisions with other profiles on the target device
                                val newMedId = UUID.randomUUID().toString()
                                medIdMap[med.medicineId] = newMedId

                                val medAssetFile = File(pDir, "assets/${med.medicineId}.jpg")
                                // Guard: Fall back to existing local medicine image if valid, or null to avoid storing dead file paths from previous devices
                                val finalImageUri = if (medAssetFile.exists()) {
                                    val medAssetsDir = File(context.filesDir, "medicines/$newMedId")
                                    medAssetsDir.mkdirs()
                                    val targetMedAsset = File(medAssetsDir, "image.jpg")
                                    medAssetFile.copyTo(targetMedAsset, overwrite = true)
                                    allStagedNewFiles.add(targetMedAsset)
                                    targetMedAsset.absolutePath
                                } else existingLocalMeds.firstOrNull { it.medicationName.trim().equals(med.medicationName.trim(), ignoreCase = true) }?.imageUri?.takeIf { File(it.removePrefix("file://")).exists() }

                                val linkedShared = resolveSharedStockForMedicine(med.sharedStockId, ConflictStrategy.OVERWRITE, decision.summary.isConflict)
                                val restoredMed = med.copy(
                                    medicineId = newMedId,
                                    userId = targetUserId,
                                    imageUri = finalImageUri,
                                    sharedStockId = linkedShared?.sharedStockId,
                                    currentStock = if (linkedShared != null) linkedShared.currentStock else med.currentStock,
                                    refillThreshold = if (linkedShared != null) linkedShared.refillThreshold else med.refillThreshold
                                )
                                restoredMedicines.add(restoredMed)
                            }

                            // Guard: Map schedule entries to remapped medicine IDs, generate deterministic entryIds, and filter out orphaned schedules referencing missing medicines to prevent ForeignKey constraint failures
                            val restoredSchedules = schedules.mapNotNull { sch ->
                                val mappedMedId = medIdMap[sch.medicineId] ?: return@mapNotNull null
                                sch.copy(
                                    entryId = createRestoredEntryId(mappedMedId, sch.entryId, sch.scheduledDateTime),
                                    userId = targetUserId,
                                    medicineId = mappedMedId
                                )
                            }

                            // Guard: Only clear targetUserId data; never delete originalUser.userId to prevent wiping unrelated local profiles sharing that ID on name conflicts (#BUG-RESTORE-ID-COLLISION)
                            database.scheduleDao().deleteScheduleByUser(targetUserId)
                            database.medicineDao().deleteMedicinesByUser(targetUserId)

                            database.userDao().insertUser(restoredUser)
                            for (med in restoredMedicines) {
                                database.medicineDao().insertMedicine(med)
                            }
                            if (restoredSchedules.isNotEmpty()) {
                                database.scheduleDao().insertScheduleEntries(restoredSchedules)
                            }

                            if (firstRestoredUserId == null) firstRestoredUserId = targetUserId
                            totalProfiles++
                            totalMedicines += restoredMedicines.size
                            totalSchedules += restoredSchedules.size
                            postCommitRescheduleUserIds.add(targetUserId)

                            val existingMedsSharedIds = existingLocalMeds.mapNotNull { it.sharedStockId }
                            replacedOverwriteSharedStockIds.addAll(existingMedsSharedIds)
                            val inactiveLocalSharedIdsAfterOverwrite = existingMedsSharedIds
                                .distinct()
                                .filter { sid ->
                                    database.medicineDao().getMedicinesBySharedStockDirect(sid).none { !it.isArchived }
                                }

                            // Guard: Cancel overwritten profile's previous alarms and notifications ONLY after Room transaction commits so rollback never strands a profile with 0 alarms
                            postCommitAlarmCancelOps.add {
                                try {
                                    val alarmScheduler = com.example.dosezy.notifications.AlarmScheduler(context)
                                    val notifManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
                                    existingSchedulesBefore.forEach { entry ->
                                        // Guard: Pass rearmSiblings = false to cancelAlarm to eliminate blocking DB lookups when wiping schedules for restore (#BUG-CANCEL-REARM-BYPASS)
                                        alarmScheduler.cancelAlarm(entry, rearmSiblings = false)
                                        alarmScheduler.cancelSnooze(entry.entryId)
                                        alarmScheduler.cancelNagging(entry.entryId)
                                        alarmScheduler.cancelSlotAlarm(entry.userId, entry.scheduledDateTime)
                                        alarmScheduler.cancelIntakeSafeguardAlarm(entry.entryId)
                                        notifManager?.cancel(entry.entryId.hashCode())
                                    }
                                    existingLocalMeds.forEach { med ->
                                        notifManager?.cancel((med.medicineId + "_refill").hashCode())
                                        // Guard: Cancel PRN next-dose eligible alarms and notifications when OVERWRITE wipes local medications
                                        alarmScheduler.cancelPrnEligibleNotification(med.medicineId)
                                        notifManager?.cancel((med.medicineId + "_prn_eligible").hashCode())
                                    }
                                    inactiveLocalSharedIdsAfterOverwrite.forEach { sharedId ->
                                        notifManager?.cancel((sharedId + "_shared_refill").hashCode())
                                    }
                                    val activeCountdown = com.example.dosezy.notifications.IntakeSafeguardManager.activeCountdown.value
                                    if (activeCountdown != null && existingSchedulesBefore.any { it.entryId == activeCountdown.entryId || activeCountdown.entryIds.contains(it.entryId) }) {
                                        com.example.dosezy.notifications.IntakeSafeguardManager.cancelCountdown(context)
                                    }
                                } catch (_: Exception) {}
                            }

                            // Guard: Delete superseded local avatar, custom alarm audio, and medicine images only after transaction succeeds
                            postCommitFileCleanupOps.add {
                                val filesDir = context.filesDir
                                try {
                                    if (oldAvatarBackupPath != null && oldAvatarBackupPath != finalPicPath?.removePrefix("file://")) {
                                        val oldAvatarFile = File(oldAvatarBackupPath)
                                        if (oldAvatarFile.exists() && oldAvatarFile.canonicalPath.startsWith(filesDir.canonicalPath + File.separator)) {
                                            oldAvatarFile.delete()
                                        }
                                    }
                                    if (existingLocalUser?.customAlarmSoundPath != null && existingLocalUser.customAlarmSoundPath != finalSoundPath) {
                                        SoundUtils.deleteCustomAudio(context, existingLocalUser.customAlarmSoundPath)
                                    }
                                    val retainedPaths = restoredMedicines.mapNotNull { it.imageUri?.removePrefix("file://") }.toSet()
                                    existingLocalMeds.forEach { oldMed ->
                                        oldMed.imageUri?.let { uriStr ->
                                            val cleanPath = uriStr.removePrefix("file://")
                                            if (!retainedPaths.contains(cleanPath)) {
                                                val file = File(cleanPath)
                                                if (file.exists() && (file.parentFile?.canonicalPath == filesDir.canonicalPath || file.canonicalPath.startsWith(filesDir.canonicalPath + File.separator))) {
                                                    file.delete()
                                                    file.parentFile?.delete()
                                                }
                                            }
                                        }
                                    }
                                } catch (_: Exception) {}
                            }

                            postCommitPrefsOps.add {
                                val emFile = File(pDir, "emergency_contacts.json")
                                val emPrefs = context.getSharedPreferences("emergency_contacts", Context.MODE_PRIVATE)
                                if (emFile.exists()) {
                                    val emJson = emFile.readText(Charsets.UTF_8)
                                    if (emJson.isNotBlank()) {
                                        emPrefs.edit().putString("contacts_json_$targetUserId", emJson).apply()
                                    } else {
                                        // Guard: Scrub stale emergency contacts when overwriting a profile with an empty emergency contacts file
                                        emPrefs.edit().remove("contacts_json_$targetUserId").apply()
                                    }
                                } else {
                                    // Guard: Scrub stale emergency contacts when overwriting a profile with a backup archive lacking emergency contacts
                                    emPrefs.edit().remove("contacts_json_$targetUserId").apply()
                                }

                                // Guard: Restore emergency country selection or scrub stale country code when overwriting profile
                                val countryFile = File(pDir, "emergency_country.txt")
                                val emergencyPrefs = context.getSharedPreferences("emergency_prefs", Context.MODE_PRIVATE)
                                if (countryFile.exists()) {
                                    val cCode = countryFile.readText(Charsets.UTF_8).trim()
                                    if (cCode.isNotBlank()) {
                                        emergencyPrefs.edit().putString("selected_country_code_$targetUserId", cCode).apply()
                                    } else {
                                        emergencyPrefs.edit().remove("selected_country_code_$targetUserId").apply()
                                    }
                                } else {
                                    emergencyPrefs.edit().remove("selected_country_code_$targetUserId").apply()
                                }

                                // Guard: Restore medicine sorting mode and remap custom order IDs, or clear stale preferences when overwriting profile (#BUG-RESTORE-CUSTOM-ORDER)
                                val orderFile = File(pDir, "medicine_order.json")
                                if (orderFile.exists()) {
                                    val orderJson = orderFile.readText(Charsets.UTF_8).trim()
                                    if (orderJson.isNotBlank()) {
                                        MedicineOrderPreferences.restoreUserOrderConfig(context, targetUserId, orderJson, medIdMap)
                                    } else {
                                        MedicineOrderPreferences.clearPreferencesForUser(context, targetUserId)
                                    }
                                } else {
                                    MedicineOrderPreferences.clearPreferencesForUser(context, targetUserId)
                                }

                                // Guard: Scrub stale preferences only when no unrelated local profile owns originalUser.userId (#BUG-RESTORE-ID-COLLISION)
                                if (decision.summary.existingLocalUserId != null &&
                                    decision.summary.existingLocalUserId != originalUser.userId &&
                                    localUsers.none { it.userId == originalUser.userId }
                                ) {
                                    emPrefs.edit().remove("contacts_json_${originalUser.userId}").apply()
                                    emergencyPrefs.edit().remove("selected_country_code_${originalUser.userId}").apply()
                                    MedicineOrderPreferences.clearPreferencesForUser(context, originalUser.userId)
                                }
                                syncRestoredUserPrefs(context, restoredUser)
                            }
                        }

                        ConflictStrategy.MERGE -> {
                            val targetUserId = decision.summary.existingLocalUserId ?: originalUser.userId
                            val existingMeds = database.medicineDao().getMedicinesByUserDirect(targetUserId)
                            if (firstRestoredUserId == null) firstRestoredUserId = targetUserId

                            val medIdMap = mutableMapOf<String, String>()
                            val newMedsToInsert = mutableListOf<Medicine>()
                            for (med in medicines) {
                                val trimmedIncomingName = med.medicationName.trim()
                                // Guard: Prefer active local matches when restoring active meds so discontinued archived meds never hide newly restored schedules
                                val match = if (!med.isArchived) {
                                    existingMeds.firstOrNull { !it.isArchived && it.medicationName.trim().equals(trimmedIncomingName, ignoreCase = true) }
                                } else {
                                    existingMeds.firstOrNull { it.isArchived && it.medicationName.trim().equals(trimmedIncomingName, ignoreCase = true) }
                                        ?: existingMeds.firstOrNull { it.medicationName.trim().equals(trimmedIncomingName, ignoreCase = true) }
                                }
                                if (match != null) {
                                    medIdMap[med.medicineId] = match.medicineId
                                } else {
                                    val newMedId = UUID.randomUUID().toString()
                                    medIdMap[med.medicineId] = newMedId

                                    val medAssetFile = File(pDir, "assets/${med.medicineId}.jpg")
                                    val finalImageUri = if (medAssetFile.exists()) {
                                        val medAssetsDir = File(context.filesDir, "medicines/$newMedId")
                                        medAssetsDir.mkdirs()
                                        val targetMedAsset = File(medAssetsDir, "image.jpg")
                                        medAssetFile.copyTo(targetMedAsset, overwrite = true)
                                        allStagedNewFiles.add(targetMedAsset)
                                        // Guard: Save canonical absolutePath without file:// scheme to ensure consistent image loading across Coil and file pickers
                                        targetMedAsset.absolutePath
                                    } else null

                                    val linkedShared = resolveSharedStockForMedicine(med.sharedStockId, ConflictStrategy.MERGE, decision.summary.isConflict)
                                    val newMed = med.copy(
                                        medicineId = newMedId,
                                        userId = targetUserId,
                                        imageUri = finalImageUri,
                                        sharedStockId = linkedShared?.sharedStockId,
                                        currentStock = if (linkedShared != null) linkedShared.currentStock else med.currentStock,
                                        refillThreshold = if (linkedShared != null) linkedShared.refillThreshold else med.refillThreshold
                                    )
                                    newMedsToInsert.add(newMed)
                                }
                            }

                            val existingSchedules = database.scheduleDao().getAllScheduleEntries(targetUserId)
                            val mergedSchedules = mutableListOf<ScheduleEntry>()

                            for (sch in schedules) {
                                val mappedMedId = medIdMap[sch.medicineId] ?: continue
                                // Guard: Apply minute-precision dedup only to scheduled doses; PRN entries use exact timestamp so same-minute ad-hoc logs are preserved
                                val duplicate = if (sch.entryId.startsWith("PRN_")) {
                                    existingSchedules.any {
                                        it.entryId.startsWith("PRN_") &&
                                        it.medicineId == mappedMedId &&
                                        it.scheduledDateTime == sch.scheduledDateTime &&
                                        it.takenAt == sch.takenAt
                                    }
                                } else {
                                    existingSchedules.any {
                                        !it.entryId.startsWith("PRN_") &&
                                        it.medicineId == mappedMedId &&
                                        it.scheduledDateTime.withSecond(0).withNano(0) == sch.scheduledDateTime.withSecond(0).withNano(0)
                                    }
                                }
                                if (!duplicate) {
                                    mergedSchedules.add(
                                        sch.copy(
                                            entryId = createRestoredEntryId(mappedMedId, sch.entryId, sch.scheduledDateTime),
                                            userId = targetUserId,
                                            medicineId = mappedMedId
                                        )
                                    )
                                }
                            }

                            // Guard: Ensure parent User entity exists before inserting child medicines and schedules to prevent SQLiteConstraintException FOREIGN KEY failures when merging into missing or deleted local profiles
                            var insertedMergeUser: User? = null
                            if (database.userDao().getUserByIdDirect(targetUserId) == null) {
                                val localUsers = database.userDao().getAllUsersDirect()
                                val avatarFile = File(pDir, "avatar.jpg")
                                val finalPicPath = if (avatarFile.exists()) {
                                    val userAssetsDir = File(context.filesDir, "profiles/$targetUserId")
                                    userAssetsDir.mkdirs()
                                    val targetAvatar = File(userAssetsDir, "avatar.jpg")
                                    avatarFile.copyTo(targetAvatar, overwrite = true)
                                    allStagedNewFiles.add(targetAvatar)
                                    targetAvatar.absolutePath
                                } else null

                                val soundAssetFile = pDir.listFiles { f -> f.isFile && f.name.startsWith("custom_alarm.") }?.firstOrNull()
                                val finalSoundPath = if (soundAssetFile != null && soundAssetFile.exists()) {
                                    val soundDir = File(context.filesDir, "custom_sounds")
                                    soundDir.mkdirs()
                                    val ext = soundAssetFile.extension.ifEmpty { "mp3" }
                                    val targetSound = File(soundDir, "custom_alarm_${System.currentTimeMillis()}_${targetUserId.take(8)}.$ext")
                                    soundAssetFile.copyTo(targetSound, overwrite = true)
                                    allStagedNewFiles.add(targetSound)
                                    targetSound.absolutePath
                                } else null

                                val resolvedAlarmSound = if (finalSoundPath != null) {
                                    originalUser.alarmSound
                                } else if (originalUser.alarmSound == AlarmSound.CUSTOM) {
                                    AlarmSound.SYSTEM_DEFAULT
                                } else {
                                    originalUser.alarmSound
                                }

                                val shouldBeCurrent = localUsers.none { it.isCurrentUser } && totalProfiles == 0
                                val restoredUser = originalUser.copy(
                                    userId = targetUserId,
                                    profilePicPath = finalPicPath,
                                    customAlarmSoundPath = finalSoundPath,
                                    alarmSound = resolvedAlarmSound,
                                    isCurrentUser = shouldBeCurrent
                                )
                                database.userDao().insertUser(restoredUser)
                                insertedMergeUser = restoredUser
                            }

                            for (newMed in newMedsToInsert) {
                                database.medicineDao().insertMedicine(newMed)
                            }
                            if (mergedSchedules.isNotEmpty()) {
                                database.scheduleDao().insertScheduleEntries(mergedSchedules)
                            }

                            totalMedicines += newMedsToInsert.size
                            totalSchedules += mergedSchedules.size
                            totalProfiles++
                            postCommitRescheduleUserIds.add(targetUserId)

                            postCommitPrefsOps.add {
                                val emFile = File(pDir, "emergency_contacts.json")
                                if (emFile.exists()) {
                                    val emJson = emFile.readText(Charsets.UTF_8)
                                    if (emJson.isNotBlank()) {
                                        val emPrefs = context.getSharedPreferences("emergency_contacts", Context.MODE_PRIVATE)
                                        if (!emPrefs.contains("contacts_json_$targetUserId")) {
                                            emPrefs.edit().putString("contacts_json_$targetUserId", emJson).apply()
                                        }
                                    }
                                }

                                // Guard: Restore per-profile emergency country selection for merged profile if not already set
                                val countryFile = File(pDir, "emergency_country.txt")
                                if (countryFile.exists()) {
                                    val cCode = countryFile.readText(Charsets.UTF_8).trim()
                                    if (cCode.isNotBlank()) {
                                        val emergencyPrefs = context.getSharedPreferences("emergency_prefs", Context.MODE_PRIVATE)
                                        if (!emergencyPrefs.contains("selected_country_code_$targetUserId")) {
                                            emergencyPrefs.edit().putString("selected_country_code_$targetUserId", cCode).apply()
                                        }
                                    }
                                }

                                // Guard: Merge medicine sorting mode and custom order into target profile if provided in backup archive (#BUG-RESTORE-CUSTOM-ORDER)
                                val orderFile = File(pDir, "medicine_order.json")
                                if (orderFile.exists()) {
                                    val orderJson = orderFile.readText(Charsets.UTF_8).trim()
                                    if (orderJson.isNotBlank()) {
                                        MedicineOrderPreferences.mergeUserOrderConfig(context, targetUserId, orderJson, medIdMap)
                                    }
                                }
                                insertedMergeUser?.let { syncRestoredUserPrefs(context, it) }
                            }
                        }

                        ConflictStrategy.SKIP -> {}
                    }
                }

                // Guard: Clean up orphaned SharedStock rows left behind after OVERWRITE deletes local medicines that were the last pool owners
                replacedOverwriteSharedStockIds.forEach { sid ->
                    if (database.medicineDao().getMedicinesBySharedStockDirect(sid).isEmpty()) {
                        database.sharedStockDao().deleteSharedStockById(sid)
                    }
                }
            }

            postCommitAlarmCancelOps.forEach { it() }
            postCommitFileCleanupOps.forEach { it() }
            for (targetUserId in postCommitRescheduleUserIds) {
                scheduleRepository.reconcileLegacyScheduleEntries(targetUserId, context)
                scheduleRepository.rescheduleAllAlarms(targetUserId, context)
            }
            postCommitPrefsOps.forEach { it() }

            tempDir.deleteRecursively()

            // Guard: Update active home screen app widgets upon successful restore so restored schedules and profiles are immediately visible (#BUG-RESTORE-WIDGET-REFRESH)
            if (totalProfiles > 0) {
                try {
                    com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgets(context)
                } catch (_: Exception) {}
            }

            // Guard: Require totalProfiles > 0 for success to prevent zero-profile imports from falsely reporting success or advancing onboarding
            return@withContext BackupResult(
                success = totalProfiles > 0,
                profilesRestored = totalProfiles,
                medicinesRestored = totalMedicines,
                schedulesRestored = totalSchedules,
                message = if (totalProfiles > 0) "Successfully imported $totalProfiles profile(s), $totalMedicines medicine(s), and $totalSchedules schedule entries!" else "No profiles were imported.",
                primaryRestoredUserId = firstRestoredUserId
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            allStagedNewFiles.forEach { runCatching { it.delete() } }
            throw e
        } catch (e: Exception) {
            // Guard: Delete all staged internal media across all profiles/strategies when batch transaction rolls back
            allStagedNewFiles.forEach { runCatching { it.delete() } }
            e.printStackTrace()
            tempDir.deleteRecursively()
            return@withContext BackupResult(false, message = "Import failed: ${e.localizedMessage}")
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun restoreFullBackupFromUri(uri: Uri): BackupResult = withContext(Dispatchers.IO) {
        val inspect = inspectBackupZip(uri)
        if (!inspect.success || inspect.tempDir == null) {
            return@withContext BackupResult(false, message = inspect.message)
        }
        val defaultDecisions = inspect.profiles.map { 
            ProfileImportDecision(
                summary = it,
                isSelected = true,
                conflictStrategy = if (it.isConflict) ConflictStrategy.CREATE_NEW else ConflictStrategy.CREATE_NEW
            )
        }
        return@withContext executeSelectiveRestore(inspect.tempDir, defaultDecisions)
    }

    internal fun parseUserFromJson(jsonStr: String): User {
        val json = JsonParser.parseString(jsonStr).asJsonObject
        // Guard: Defensively parse user enums with .trim().uppercase(Locale.ROOT) to avoid Turkish/Azerbaijani locale corruption
        val genderVal = json.get("gender")?.takeUnless { it.isJsonNull }?.asString?.let { runCatching { Gender.valueOf(it.trim().uppercase(java.util.Locale.ROOT)) }.getOrNull() } ?: Gender.DO_NOT_SPECIFY
        val themeVal = json.get("theme")?.takeUnless { it.isJsonNull }?.asString?.let { runCatching { Theme.valueOf(it.trim().uppercase(java.util.Locale.ROOT)) }.getOrNull() } ?: Theme.SYSTEM
        val timeFormatVal = json.get("timeFormat")?.takeUnless { it.isJsonNull }?.asString?.let { runCatching { TimeFormat.valueOf(it.trim().uppercase(java.util.Locale.ROOT)) }.getOrNull() } ?: TimeFormat.SYSTEM
        val languageVal = json.get("language")?.takeUnless { it.isJsonNull }?.asString?.let { runCatching { Language.valueOf(it.trim().uppercase(java.util.Locale.ROOT)) }.getOrNull() } ?: Language.SYSTEM
        val alarmSoundVal = json.get("alarmSound")?.takeUnless { it.isJsonNull }?.asString?.let { runCatching { AlarmSound.valueOf(it.trim().uppercase(java.util.Locale.ROOT)) }.getOrNull() } ?: AlarmSound.SYSTEM_DEFAULT
        val notificationIconStyleVal = json.get("notificationIconStyle")?.takeUnless { it.isJsonNull }?.asString?.let {
            runCatching { com.example.dosezy.data.model.NotificationIconStyle.valueOf(it.trim().uppercase(java.util.Locale.ROOT)) }.getOrNull()
        } ?: com.example.dosezy.data.model.NotificationIconStyle.DEFAULT
        val weekendDaysVal = json.get("weekendDays")?.takeUnless { it.isJsonNull }?.asString?.let {
            runCatching { com.example.dosezy.data.model.WeekendDays.valueOf(it.trim().uppercase(java.util.Locale.ROOT)) }.getOrNull()
        } ?: com.example.dosezy.data.model.WeekendDays.SYSTEM
        val parsedAvatarIcon = json.get("avatarIcon")?.takeUnless { it.isJsonNull }?.asString?.trim()?.takeIf { it.isNotBlank() }
        val parsedAvatarColor = json.get("avatarColor")?.takeUnless { it.isJsonNull }?.asString?.let {
            com.example.dosezy.ui.components.normalizeHexColorInput(it)
        }

        return User(
            userId = json.get("userId")?.takeUnless { it.isJsonNull }?.asString ?: UUID.randomUUID().toString(),
            fullName = json.get("fullName")?.takeUnless { it.isJsonNull }?.asString?.trim()?.ifBlank { "Restored User" } ?: "Restored User",
            // Guard: Clamp user age to valid human range (0..150) to sanitize corrupted or negative values (#BUG-BACKUP-NUMERIC-SANITIZATION)
            age = json.get("age")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull()?.coerceIn(0, 150) ?: 30,
            gender = genderVal,
            contactNumber = json.get("contactNumber")?.takeUnless { it.isJsonNull }?.asString ?: "",
            profilePicPath = json.get("profilePicPath")?.let { if (it.isJsonNull) null else it.asString },
            avatarIcon = parsedAvatarIcon,
            avatarColor = parsedAvatarColor,
            isCurrentUser = json.get("isCurrentUser")?.takeUnless { it.isJsonNull }?.runCatching { asBoolean }?.getOrNull() ?: false,
            theme = themeVal,
            timeFormat = timeFormatVal,
            language = languageVal,
            considerLateAfter = json.get("considerLateAfter")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull()?.let {
                val normalized = if (it in 1..14) it * 60 else it
                normalized.coerceIn(1, 1440)
            } ?: 180,
            considerMissedAfter = json.get("considerMissedAfter")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull()?.let {
                val normalized = if (it in 1..14) it * 60 else it
                normalized.coerceIn(1, 1440)
            } ?: 360,
            // Guard: Clamp snooze duration (1..120 mins) to prevent alarm scheduler overflow or zero intervals (#BUG-BACKUP-NUMERIC-SANITIZATION)
            snoozeDuration = json.get("snoozeDuration")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull()?.coerceIn(1, 120) ?: 10,
            allergies = json.get("allergies")?.let { if (it.isJsonNull) null else it.asString },
            medicalConditions = json.get("medicalConditions")?.let { if (it.isJsonNull) null else it.asString },
            naggingRemindersEnabled = json.get("naggingRemindersEnabled")?.takeUnless { it.isJsonNull }?.runCatching { asBoolean }?.getOrNull() ?: false,
            // Guard: Preserve 0 sentinel (continuous nagging until taken) while bounding finite repeat counts to 0..20
            naggingIntervalMinutes = json.get("naggingIntervalMinutes")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull()?.coerceIn(1, 60) ?: 5,
            naggingMaxRepeats = json.get("naggingMaxRepeats")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull()?.coerceIn(0, 20) ?: 3,
            alarmSound = alarmSoundVal,
            customAlarmSoundPath = json.get("customAlarmSoundPath")?.let { if (it.isJsonNull || it.asString.isBlank()) null else it.asString },
            customAlarmSoundTitle = json.get("customAlarmSoundTitle")?.let { if (it.isJsonNull || it.asString.isBlank()) null else it.asString },
            // Guard: Preserve -1 sentinel (single-play once alarm) alongside 0 (continuous) and 1..3600 seconds
            alarmDurationSeconds = json.get("alarmDurationSeconds")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull()?.coerceIn(-1, 3600) ?: 0,
            allowDoseSkipping = json.get("allowDoseSkipping")?.takeUnless { it.isJsonNull }?.runCatching { asBoolean }?.getOrNull() ?: false,
            allowCustomDoseTime = json.get("allowCustomDoseTime")?.takeUnless { it.isJsonNull }?.runCatching { asBoolean }?.getOrNull() ?: false,
            allowDoseAdjustment = json.get("allowDoseAdjustment")?.takeUnless { it.isJsonNull }?.runCatching { asBoolean }?.getOrNull() ?: false,
            hideAddMedicineNavButton = json.get("hideAddMedicineNavButton")?.takeUnless { it.isJsonNull }?.runCatching { asBoolean }?.getOrNull() ?: false,
            allowDoseUndo = json.get("allowDoseUndo")?.takeUnless { it.isJsonNull }?.runCatching { asBoolean }?.getOrNull() ?: false,
            allowDoseNotes = json.get("allowDoseNotes")?.takeUnless { it.isJsonNull }?.runCatching { asBoolean }?.getOrNull() ?: false,
            promptDoseNotes = json.get("promptDoseNotes")?.takeUnless { it.isJsonNull }?.runCatching { asBoolean }?.getOrNull() ?: false,
            // Guard: Defensively parse slide actions, timeline mode, and thicker calendar highlight with non-breaking defaults for legacy backup archives
            slideActionsEnabled = json.get("slideActionsEnabled")?.takeUnless { it.isJsonNull }?.runCatching { asBoolean }?.getOrNull() ?: true,
            timelineModeEnabled = json.get("timelineModeEnabled")?.takeUnless { it.isJsonNull }?.runCatching { asBoolean }?.getOrNull() ?: false,
            thickerCalendarDayHighlight = json.get("thickerCalendarDayHighlight")?.takeUnless { it.isJsonNull }?.runCatching { asBoolean }?.getOrNull() ?: false,
            // Guard: Defensively parse intake safeguard preferences with non-breaking defaults for legacy backup archives (#104)
            intakeSafeguardEnabled = json.get("intakeSafeguardEnabled")?.takeUnless { it.isJsonNull }?.runCatching { asBoolean }?.getOrNull() ?: false,
            // Guard: Clamp intake countdown seconds (10..600s) to prevent zero or negative buffer intervals (#BUG-BACKUP-NUMERIC-SANITIZATION)
            intakeCountdownSeconds = json.get("intakeCountdownSeconds")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull()?.coerceIn(10, 600) ?: 120,
            // Guard: Defensively parse lockscreen privacy and custom snooze popup settings for legacy backup archives
            lockscreenDetailsEnabled = json.get("lockscreenDetailsEnabled")?.takeUnless { it.isJsonNull }?.runCatching { asBoolean }?.getOrNull() ?: true,
            customSnoozePopupEnabled = json.get("customSnoozePopupEnabled")?.takeUnless { it.isJsonNull }?.runCatching { asBoolean }?.getOrNull() ?: false,
            // Guard: Defensively parse reminder delivery style with fallback to ALARM for legacy backup archives (#111)
            reminderType = json.get("reminderType")?.takeUnless { it.isJsonNull }?.asString?.let { runCatching { com.example.dosezy.data.model.ReminderType.valueOf(it.trim().uppercase(java.util.Locale.ROOT)) }.getOrNull() } ?: com.example.dosezy.data.model.ReminderType.ALARM,
            // Guard: Defensively parse slotRollupEnabled, notificationIconStyle, and weekendDays for legacy backup archives (#138, #184, #191)
            slotRollupEnabled = json.get("slotRollupEnabled")?.takeUnless { it.isJsonNull }?.runCatching { asBoolean }?.getOrNull() ?: false,
            notificationIconStyle = notificationIconStyleVal,
            weekendDays = weekendDaysVal
        )
    }

    private fun JsonObject.optJsonIntList(key: String): List<Int>? {
        val elem = get(key) ?: return null
        if (elem.isJsonNull || !elem.isJsonArray) return null
        return elem.asJsonArray.mapNotNull { if (it.isJsonNull) null else runCatching { it.asInt }.getOrNull() }
    }

    internal fun parseMedicinesFromJson(jsonStr: String): List<Medicine> {
        val array = try { JsonParser.parseString(jsonStr).asJsonArray } catch (_: Exception) { return emptyList() }
        val list = mutableListOf<Medicine>()
        for (elem in array) {
            val obj = try { elem.asJsonObject } catch (_: Exception) { continue }
            val timesArray = if (obj.has("scheduledTimes") && !obj.get("scheduledTimes").isJsonNull && obj.get("scheduledTimes").isJsonArray) {
                obj.getAsJsonArray("scheduledTimes")
            } else JsonArray()
            val timesList = timesArray.mapNotNull {
                try { LocalTime.parse(it.asString) } catch (_: Exception) { null }
            }
            val weekendTimesList = if (obj.has("weekendScheduledTimes") && !obj.get("weekendScheduledTimes").isJsonNull && obj.get("weekendScheduledTimes").isJsonArray) {
                obj.getAsJsonArray("weekendScheduledTimes").mapNotNull {
                    try { LocalTime.parse(it.asString) } catch (_: Exception) { null }
                }.takeIf { it.isNotEmpty() }
            } else null

            // Guard: Defensively parse frequency object (nested or flattened from DataExporter/legacy backups) to prevent resetting non-daily schedules to DAILY
            val freqObj = if (obj.has("frequency") && !obj.get("frequency").isJsonNull && obj.get("frequency").isJsonObject) {
                obj.getAsJsonObject("frequency")
            } else null

            val frequency = if (freqObj != null) {
                val freqPattern = try {
                    FrequencyPattern.valueOf((freqObj.get("pattern")?.takeUnless { it.isJsonNull }?.asString ?: "DAILY").trim().uppercase(java.util.Locale.ROOT))
                } catch (_: Exception) {
                    FrequencyPattern.DAILY
                }
                // Guard: Safely handle JSON null or non-array selectedDaysOfWeek/Month so serializeNulls backups never throw ClassCastException
                val selectedDaysOfWeek = freqObj.optJsonIntList("selectedDaysOfWeek")
                val selectedDaysOfMonth = freqObj.optJsonIntList("selectedDaysOfMonth")
                Frequency(
                    pattern = freqPattern,
                    daysPerWeek = freqObj.get("daysPerWeek")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull(),
                    daysPerMonth = freqObj.get("daysPerMonth")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull(),
                    selectedDaysOfWeek = selectedDaysOfWeek,
                    selectedDaysOfMonth = selectedDaysOfMonth,
                    intervalHours = freqObj.get("intervalHours")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull(),
                    intervalMinutes = freqObj.get("intervalMinutes")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull(),
                    intervalDays = freqObj.get("intervalDays")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull(),
                    intervalWeeks = freqObj.get("intervalWeeks")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull(),
                    // Guard: Restore rolling interval flag from frequency JSON object (#119)
                    isRollingInterval = freqObj.get("isRollingInterval")?.takeUnless { it.isJsonNull }?.runCatching { asBoolean }?.getOrNull() ?: false,
                    cycleActiveDays = freqObj.get("cycleActiveDays")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull(),
                    cycleRestDays = freqObj.get("cycleRestDays")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull(),
                    asNeededIntervalHours = freqObj.get("asNeededIntervalHours")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull(),
                    asNeededNotifyEligible = freqObj.get("asNeededNotifyEligible")?.takeUnless { it.isJsonNull }?.runCatching { asBoolean }?.getOrNull() ?: true
                )
            } else if (obj.has("frequencyPattern") || obj.has("pattern")) {
                // Guard: Support flattened frequency attributes from DataExporter exports and legacy backups to prevent silent schedule corruption
                val rawPattern = (obj.get("frequencyPattern") ?: obj.get("pattern"))?.takeUnless { it.isJsonNull }?.asString ?: "DAILY"
                val freqPattern = try {
                    FrequencyPattern.valueOf(rawPattern.trim().uppercase(java.util.Locale.ROOT))
                } catch (_: Exception) {
                    FrequencyPattern.DAILY
                }
                // Guard: Safely handle JSON null or non-array selectedDaysOfWeek/Month on flattened backup records
                val selectedDaysOfWeek = obj.optJsonIntList("selectedDaysOfWeek")
                val selectedDaysOfMonth = obj.optJsonIntList("selectedDaysOfMonth")
                Frequency(
                    pattern = freqPattern,
                    daysPerWeek = obj.get("daysPerWeek")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull(),
                    daysPerMonth = obj.get("daysPerMonth")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull(),
                    selectedDaysOfWeek = selectedDaysOfWeek,
                    selectedDaysOfMonth = selectedDaysOfMonth,
                    intervalHours = obj.get("intervalHours")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull(),
                    intervalMinutes = obj.get("intervalMinutes")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull(),
                    intervalDays = obj.get("intervalDays")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull(),
                    intervalWeeks = obj.get("intervalWeeks")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull(),
                    // Guard: Restore rolling interval flag from flattened frequency properties (#119)
                    isRollingInterval = obj.get("isRollingInterval")?.takeUnless { it.isJsonNull }?.runCatching { asBoolean }?.getOrNull() ?: false,
                    cycleActiveDays = obj.get("cycleActiveDays")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull(),
                    cycleRestDays = obj.get("cycleRestDays")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull(),
                    asNeededIntervalHours = obj.get("asNeededIntervalHours")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull(),
                    asNeededNotifyEligible = obj.get("asNeededNotifyEligible")?.takeUnless { it.isJsonNull }?.runCatching { asBoolean }?.getOrNull() ?: true
                )
            } else {
                Frequency(FrequencyPattern.DAILY)
            }

            // Guard: Defensively parse pill shape with .trim().uppercase(Locale.ROOT) to prevent silent fallback to ROUND on lowercase strings
            val pillShape = obj.get("pillShape")?.takeUnless { it.isJsonNull }?.asString?.let { runCatching { PillShape.valueOf(it.trim().uppercase(java.util.Locale.ROOT)) }.getOrNull() } ?: PillShape.ROUND
            val pillColor = obj.get("pillColor")?.takeUnless { it.isJsonNull }?.asString ?: "#1193D4"
            // Guard: Parse epoch-millis and ISO-8601 date strings to prevent dropping course bounds on restore
            val startDate = obj.get("startDate")?.takeUnless { it.isJsonNull }?.asString?.let { raw ->
                raw.trim().toLongOrNull()?.let { millis ->
                    java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneOffset.UTC).toLocalDate()
                } ?: runCatching { LocalDate.parse(raw.trim()) }.getOrNull()
            }
            val endDate = obj.get("endDate")?.takeUnless { it.isJsonNull }?.asString?.let { raw ->
                raw.trim().toLongOrNull()?.let { millis ->
                    java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneOffset.UTC).toLocalDate()
                } ?: runCatching { LocalDate.parse(raw.trim()) }.getOrNull()
            }

            // Guard: Safe-extract required primitives with sane defaults to prevent NullPointerException from aborting archive inspection
            val medName = obj.get("medicationName")?.takeUnless { it.isJsonNull }?.asString ?: "Unknown Medication"
            val medId = obj.get("medicineId")?.takeUnless { it.isJsonNull }?.asString ?: UUID.randomUUID().toString()
            val uId = obj.get("userId")?.takeUnless { it.isJsonNull }?.asString ?: ""
            // Guard: Safe-parse dosage unit with Locale.ROOT normalization for aliases (puffs, actuations, ampules, mEq, IU, g, none) and fallback to TABLET
            val dosageUnitVal = obj.get("dosageUnit")?.takeUnless { it.isJsonNull }?.asString?.let { raw ->
                val normalized = raw.trim().uppercase(java.util.Locale.ROOT)
                when (normalized) {
                    "G", "GRAM", "GRAMS", "GM", "GMS" -> DosageUnit.G
                    "IU", "I.U.", "INTERNATIONAL UNIT", "INTERNATIONAL UNITS" -> DosageUnit.IU
                    "NONE", "BLANK", "NO_DOSAGE" -> DosageUnit.NONE
                    "MEQ", "MILLIEQUIVALENT", "MILLIEQUIVALENTS" -> DosageUnit.MEQ
                    "PUFF", "PUFFS", "ACTUATION", "ACTUATIONS" -> DosageUnit.PUFF
                    "AMPULE", "AMPULES", "AMP", "AMPOULE", "AMPOULES" -> DosageUnit.AMPULE
                    "SPRAY", "SPRAYS" -> DosageUnit.SPRAY
                    "SACHET", "SACHETS", "PACKET", "PACKETS" -> DosageUnit.SACHET
                    "SCOOP", "SCOOPS" -> DosageUnit.SCOOP
                    else -> runCatching { DosageUnit.valueOf(normalized) }.getOrNull()
                }
            } ?: DosageUnit.TABLET
            // Guard: Validate dosage amount to be positive and finite (allowing 0.0 only for DosageUnit.NONE), defaulting to 1.0 to prevent corrupted or NaN dosage calculations (#BUG-BACKUP-NUMERIC-SANITIZATION)
            val rawParsedDosage = obj.get("dosage")?.takeUnless { it.isJsonNull }?.runCatching { asDouble }?.getOrNull()
            val dosageVal = if (dosageUnitVal == DosageUnit.NONE) {
                rawParsedDosage?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
            } else {
                rawParsedDosage?.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
            }
            val medicationFormVal = obj.get("medicationForm")?.takeUnless { it.isJsonNull }?.asString?.let { raw ->
                runCatching { MedicationForm.valueOf(raw.trim().uppercase(java.util.Locale.ROOT)) }.getOrNull()
            }
            // Guard: Ensure timesPerDay is at least 1 to prevent division by zero in recurrence calculations (#BUG-BACKUP-NUMERIC-SANITIZATION)
            val timesPerDayVal = obj.get("timesPerDay")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull()?.coerceAtLeast(1) ?: 1
            // Guard: Defensively parse per-medicine reminderType override with fallback to null (#111)
            val reminderTypeVal = obj.get("reminderType")?.takeUnless { it.isJsonNull }?.asString?.let { runCatching { com.example.dosezy.data.model.ReminderType.valueOf(it.trim().uppercase(java.util.Locale.ROOT)) }.getOrNull() }

            val med = Medicine(
                medicineId = medId,
                userId = uId,
                medicationName = medName,
                dosage = dosageVal,
                dosageUnit = dosageUnitVal,
                timesPerDay = timesPerDayVal,
                frequency = frequency,
                scheduledTimes = timesList,
                imageUri = obj.get("imageUri")?.takeUnless { it.isJsonNull }?.asString,
                // Guard: Defensively parse stock amounts as finite non-negative Double to sanitize NaN or negative values (#BUG-BACKUP-NUMERIC-SANITIZATION)
                currentStock = obj.get("currentStock")?.takeUnless { it.isJsonNull }?.runCatching { asDouble }?.getOrNull()?.takeIf { it.isFinite() && it >= 0.0 },
                refillThreshold = obj.get("refillThreshold")?.takeUnless { it.isJsonNull }?.runCatching { asDouble }?.getOrNull()?.takeIf { it.isFinite() && it >= 0.0 },
                sharedStockId = obj.get("sharedStockId")?.takeUnless { it.isJsonNull }?.asString?.takeIf { it.isNotBlank() },
                autoDeductOnTake = obj.get("autoDeductOnTake")?.takeUnless { it.isJsonNull }?.runCatching { asBoolean }?.getOrNull() ?: true,
                pillShape = pillShape,
                pillColor = pillColor,
                notes = obj.get("notes")?.takeUnless { it.isJsonNull }?.asString,
                startDate = startDate,
                endDate = endDate,
                durationDays = obj.get("durationDays")?.takeUnless { it.isJsonNull }?.runCatching { asInt }?.getOrNull()?.takeIf { it > 0 },
                isArchived = obj.get("isArchived")?.takeUnless { it.isJsonNull }?.runCatching { asBoolean }?.getOrNull() ?: false,
                customDosages = if (obj.has("customDosages") && !obj.get("customDosages").isJsonNull && obj.get("customDosages").isJsonObject) {
                    val cObj = obj.getAsJsonObject("customDosages")
                    val map = mutableMapOf<String, Double>()
                    cObj.entrySet().forEach { (k, v) ->
                        try {
                            val d = v.asDouble
                            // Guard: Sanitize custom dosage entries to finite positive values only (#BUG-BACKUP-NUMERIC-SANITIZATION)
                            if (d.isFinite() && d > 0.0) {
                                map[k] = d
                            }
                        } catch (_: Exception) {}
                    }
                    if (map.isNotEmpty()) map else null
                } else null,
                reminderType = reminderTypeVal,
                medicationForm = medicationFormVal,
                weekendScheduledTimes = weekendTimesList,
                phases = if (obj.has("phases") && !obj.get("phases").isJsonNull && obj.get("phases").isJsonArray) {
                    com.example.dosezy.data.converters.Converters().toMedicationPhaseList(obj.getAsJsonArray("phases").toString())
                } else null
            )
            list.add(med)
        }
        return list
    }

    internal fun parseSharedStocksFromJson(jsonStr: String): List<SharedStock> {
        val array = try { JsonParser.parseString(jsonStr).asJsonArray } catch (_: Exception) { return emptyList() }
        val list = mutableListOf<SharedStock>()
        for (elem in array) {
            val obj = try { elem.asJsonObject } catch (_: Exception) { continue }
            val sharedId = obj.get("sharedStockId")?.takeUnless { it.isJsonNull }?.asString?.takeIf { it.isNotBlank() } ?: continue
            val medName = obj.get("medicationName")?.takeUnless { it.isJsonNull }?.asString?.takeIf { it.isNotBlank() } ?: continue
            val stockName = obj.get("name")?.takeUnless { it.isJsonNull }?.asString?.takeIf { it.isNotBlank() } ?: "Shared Stock"
            val normName = obj.get("normalizedMedicationName")?.takeUnless { it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
                ?: SharedStock.normalizeMedicationName(medName)
            val createdByUserId = obj.get("createdByUserId")?.takeUnless { it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
            val createdByName = obj.get("createdByName")?.takeUnless { it.isJsonNull }?.asString ?: ""
            val currentStock = obj.get("currentStock")?.takeUnless { it.isJsonNull }?.runCatching { asDouble }?.getOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
            val refillThreshold = obj.get("refillThreshold")?.takeUnless { it.isJsonNull }?.runCatching { asDouble }?.getOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
            val createdAt = obj.get("createdAtMillis")?.takeUnless { it.isJsonNull }?.runCatching { asLong }?.getOrNull() ?: System.currentTimeMillis()
            list.add(
                SharedStock(
                    sharedStockId = sharedId,
                    name = stockName,
                    medicationName = medName,
                    normalizedMedicationName = normName,
                    createdByUserId = createdByUserId,
                    createdByName = createdByName,
                    currentStock = currentStock,
                    refillThreshold = refillThreshold,
                    createdAtMillis = createdAt
                )
            )
        }
        return list
    }

    internal fun parseSchedulesFromJson(jsonStr: String): List<ScheduleEntry> {
        val array = try { JsonParser.parseString(jsonStr).asJsonArray } catch (_: Exception) { return emptyList() }
        val list = mutableListOf<ScheduleEntry>()
        for (elem in array) {
            val obj = try { elem.asJsonObject } catch (_: Exception) { continue }
            // Guard: Safe-extract scheduledDateTime and skip entry if missing or invalid to prevent unhandled NPE aborting zip inspection
            val rawScheduledTime = obj.get("scheduledDateTime")?.takeUnless { it.isJsonNull }?.asString ?: continue
            // Guard: Decode epoch-millis and UTC timestamps using ZoneOffset.UTC matching Converters.kt to prevent local timezone drift on import
            val parsedScheduledTime = rawScheduledTime.toLongOrNull()?.let {
                java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneOffset.UTC).toLocalDateTime()
            } ?: try {
                LocalDateTime.parse(rawScheduledTime)
            } catch (_: Exception) {
                try {
                    java.time.OffsetDateTime.parse(rawScheduledTime).toLocalDateTime()
                } catch (_: Exception) {
                    try {
                        java.time.Instant.parse(rawScheduledTime).atZone(java.time.ZoneOffset.UTC).toLocalDateTime()
                    } catch (_: Exception) {
                        LocalDateTime.now()
                    }
                }
            }

            val entryIdVal = obj.get("entryId")?.takeUnless { it.isJsonNull }?.asString ?: UUID.randomUUID().toString()
            val userIdVal = obj.get("userId")?.takeUnless { it.isJsonNull }?.asString ?: ""
            val medicineIdVal = obj.get("medicineId")?.takeUnless { it.isJsonNull }?.asString ?: continue
            // Guard: Defensively parse medication status with .trim().uppercase(Locale.ROOT) to prevent resetting history to PENDING under non-English locales
            val statusVal = obj.get("status")?.takeUnless { it.isJsonNull }?.asString?.let { runCatching { MedicationStatus.valueOf(it.trim().uppercase(java.util.Locale.ROOT)) }.getOrNull() } ?: MedicationStatus.PENDING

            val entry = ScheduleEntry(
                entryId = entryIdVal,
                userId = userIdVal,
                medicineId = medicineIdVal,
                scheduledDateTime = parsedScheduledTime,
                status = statusVal,
                // Guard: Handle epoch-millis, standard ISO, offset ISO, and UTC Instant strings to prevent dropping completion timestamps
                takenAt = obj.get("takenAt")?.takeUnless { it.isJsonNull }?.asString?.let { raw ->
                    raw.toLongOrNull()?.let { millis ->
                        java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneOffset.UTC).toLocalDateTime()
                    } ?: runCatching { LocalDateTime.parse(raw) }.getOrNull()
                      ?: runCatching { java.time.OffsetDateTime.parse(raw).toLocalDateTime() }.getOrNull()
                      ?: runCatching { java.time.Instant.parse(raw).atZone(java.time.ZoneOffset.UTC).toLocalDateTime() }.getOrNull()
                },
                skipReason = obj.get("skipReason")?.takeUnless { it.isJsonNull }?.asString,
                // Guard: Sanitize schedule entry dosage override to positive finite values (#BUG-BACKUP-NUMERIC-SANITIZATION)
                dosage = obj.get("dosage")?.takeUnless { it.isJsonNull }?.runCatching { asDouble }?.getOrNull()?.takeIf { it.isFinite() && it > 0.0 },
                doseNotes = obj.get("doseNotes")?.takeUnless { it.isJsonNull }?.asString
            )
            list.add(entry)
        }
        return list
    }

    private fun syncRestoredUserPrefs(context: Context, user: User) {
        val themeStr = user.theme.name.lowercase(java.util.Locale.ROOT)
        com.example.dosezy.widget.DosezyWidgetPrefs.saveWidgetProfileTheme(
            context = context,
            userId = user.userId,
            theme = themeStr,
            isCurrentProfile = user.isCurrentUser
        )
        com.example.dosezy.widget.DosezyWidgetPrefs.saveWidgetProfileStrongBorders(
            context = context,
            userId = user.userId,
            enabled = user.thickerCalendarDayHighlight,
            isCurrentProfile = user.isCurrentUser
        )
        if (user.isCurrentUser) {
            context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                .edit()
                .putString("theme", themeStr)
                .putBoolean("strong_borders_enabled", user.thickerCalendarDayHighlight)
                .putBoolean("lockscreen_details_enabled", user.lockscreenDetailsEnabled)
                .putString(
                    com.example.dosezy.notifications.MedicineAlarmReceiver.PREF_NOTIFICATION_ICON_STYLE,
                    user.notificationIconStyle.name
                )
                .putString("selected_language", user.language.name)
                .apply()
        }
    }

    // Guard: Generate deterministic entryId identical to ScheduleRecurrenceEngine to prevent duplicate schedule entries on auto-extend or medication update
    internal fun createRestoredEntryId(medicineId: String, originalEntryId: String, scheduledDateTime: LocalDateTime): String {
        return if (originalEntryId.startsWith("PRN_")) {
            "PRN_${UUID.randomUUID()}"
        } else {
            val cleanTime = scheduledDateTime.toLocalTime().withSecond(0).withNano(0)
            "${medicineId}_${scheduledDateTime.toLocalDate()}_$cleanTime".replace(":", "_").replace("-", "_")
        }
    }
}
