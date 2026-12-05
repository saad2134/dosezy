package com.example.dosezy.utils

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.example.dosezy.R

data class InstallSourceDetails(
    val sourceName: String,
    val installerPackage: String?,
    val storeUri: String,
    val webFallbackUrl: String
)

/**
 * Play-flavor update helper.
 * Guard: Compile-time flavor isolation (AGENTS.md Section 3B) - never queries installer package names
 * at runtime or embeds external APK / third-party store URIs in Google Play builds.
 */
object InstallSourceUtils {

    fun detectInstallSource(context: Context): InstallSourceDetails {
        val packageName = context.packageName
        return InstallSourceDetails(
            sourceName = "Google Play Store",
            installerPackage = "com.android.vending",
            storeUri = "market://details?id=$packageName",
            webFallbackUrl = "https://play.google.com/store/apps/details?id=$packageName"
        )
    }

    fun checkForUpdates(context: Context) {
        val sourceDetails = detectInstallSource(context)
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(sourceDetails.storeUri)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            openWebFallback(context, sourceDetails.webFallbackUrl)
        } catch (_: Exception) {
            openWebFallback(context, sourceDetails.webFallbackUrl)
        }
    }

    private fun openWebFallback(context: Context, webUrl: String) {
        try {
            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(webUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(webIntent)
        } catch (_: Exception) {
            Toast.makeText(
                context,
                context.getString(R.string.no_browser_found),
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
