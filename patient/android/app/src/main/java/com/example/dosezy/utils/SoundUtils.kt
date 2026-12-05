package com.example.dosezy.utils

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import java.io.File
import java.io.FileOutputStream

object SoundUtils {
    private const val TAG = "SoundUtils"

    fun getFileName(context: Context, uri: Uri): String {
        var name = "Custom Sound"
        try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex != -1 && cursor.moveToFirst()) {
                    val displayName = cursor.getString(nameIndex)
                    if (!displayName.isNullOrBlank()) {
                        name = displayName
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error getting file name from uri", e)
        }
        return name
    }

    fun saveCustomAudio(context: Context, uri: Uri): Pair<File?, String> {
        val fileName = getFileName(context, uri)
        var targetFile: File? = null
        return try {
            // Guard: Fail fast when ContentResolver cannot open the URI so a missing/revoked audio file never returns a non-existent path
            val input = context.contentResolver.openInputStream(uri) ?: return Pair(null, fileName)
            val customSoundsDir = File(context.filesDir, "custom_sounds").apply { mkdirs() }
            // Guard: Sanitize file extension to alphanumeric only (max 5 chars) to prevent path traversal or malformed files in internal storage
            val rawExt = if (fileName.contains('.')) fileName.substringAfterLast('.') else "mp3"
            val extension = rawExt.filter { it.isLetterOrDigit() }.take(5).ifEmpty { "mp3" }
            targetFile = File(customSoundsDir, "custom_alarm_${System.currentTimeMillis()}.$extension")

            input.use { stream ->
                FileOutputStream(targetFile).use { output ->
                    stream.copyTo(output)
                }
            }
            Pair(targetFile, fileName)
        } catch (e: Exception) {
            try { targetFile?.delete() } catch (_: Exception) {}
            Log.e(TAG, "Failed to copy custom audio file to app storage", e)
            Pair(null, fileName)
        }
    }

    // Guard: Validate canonicalPath within context.filesDir/custom_sounds to prevent internal storage leaks and path traversal when unlinking audio files
    fun deleteCustomAudio(context: Context, path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        return try {
            val cleanPath = path.removePrefix("file://")
            val file = File(cleanPath)
            val soundsDir = File(context.filesDir, "custom_sounds")
            if (file.exists() && (file.parentFile?.canonicalPath == soundsDir.canonicalPath ||
                    file.canonicalPath.startsWith(soundsDir.canonicalPath + File.separator))) {
                file.delete()
            } else {
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete custom audio file: ${e.message}", e)
            false
        }
    }
}
