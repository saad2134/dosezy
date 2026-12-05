package com.example.dosezy.utils

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import com.example.dosezy.R

data class InstallSourceDetails(
    val sourceName: String,
    val installerPackage: String?,
    val storeUri: String,
    val webFallbackUrl: String
)

/**
 * FOSS-flavor update helper.
 * Routes F-Droid, IzzyOnDroid, alternative FOSS stores, and direct GitHub Releases updates.
 */
object InstallSourceUtils {

    fun detectInstallSource(context: Context): InstallSourceDetails {
        val pm = context.packageManager
        val packageName = context.packageName

        val installerPackage = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                pm.getInstallSourceInfo(packageName).installingPackageName
            } catch (_: Exception) {
                null
            }
        } else {
            @Suppress("DEPRECATION")
            pm.getInstallerPackageName(packageName)
        }

        return when (installerPackage) {
            "org.fdroid.fdroid", "org.fdroid.fdroid.privileged", "com.looker.fdroid" -> InstallSourceDetails(
                sourceName = "F-Droid / IzzyOnDroid",
                installerPackage = installerPackage,
                storeUri = "fdroid.app://details?id=$packageName",
                webFallbackUrl = "https://fdroid.org/en/packages/$packageName"
            )
            "com.aurora.store" -> InstallSourceDetails(
                sourceName = "Aurora Store",
                installerPackage = installerPackage,
                storeUri = "market://details?id=$packageName",
                webFallbackUrl = "https://aurorastore.org"
            )
            else -> InstallSourceDetails(
                sourceName = "GitHub Release / Direct Sideload",
                installerPackage = installerPackage,
                storeUri = "https://github.com/saad2134/dosezy/releases",
                webFallbackUrl = "https://github.com/saad2134/dosezy/releases"
            )
        }
    }

    fun checkForUpdates(context: Context) {
        val sourceDetails = detectInstallSource(context)
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(sourceDetails.storeUri)).apply {
                sourceDetails.installerPackage?.let { pkg ->
                    setPackage(pkg)
                }
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            try {
                val fallbackStoreIntent = Intent(Intent.ACTION_VIEW, Uri.parse(sourceDetails.storeUri)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallbackStoreIntent)
            } catch (_: Exception) {
                openWebFallback(context, sourceDetails.webFallbackUrl)
            }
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
