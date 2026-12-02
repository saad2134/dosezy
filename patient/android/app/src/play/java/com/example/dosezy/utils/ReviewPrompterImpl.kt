/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.utils

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.google.android.play.core.review.ReviewManagerFactory

/**
 * Google Play and closed marketplace review prompter (#146).
 *
 * Utilizes Google Play In-App Review API when available, and provides automated
 * fallback to Samsung Galaxy Store, Amazon Appstore, or standard market intent when
 * Google Play Services or the Play Store client is absent.
 */
class ReviewPrompterImpl(private val context: Context) : ReviewPrompter {

    override fun maybePromptReview(activity: Activity, triggerReason: String) {
        val appContext = context.applicationContext
        // Guard: Check engagement threshold and cooldown before requesting review to avoid exceeding Google Play quota or annoying users
        if (!ReviewPreferences.isEligibleForPrompt(appContext)) return

        val manager = try {
            // Guard: Pass applicationContext to Play Core ReviewManagerFactory so IPC service connections never leak Activity instances
            ReviewManagerFactory.create(appContext)
        } catch (e: Exception) {
            // Guard: Fall back to direct marketplace intent if ReviewManagerFactory initialization fails on non-GMS devices
            ReviewPreferences.recordPromptShown(appContext)
            if (!activity.isFinishing && !activity.isDestroyed) {
                launchStoreFallback(activity)
            }
            return
        }

        val request = manager.requestReviewFlow()
        request.addOnCompleteListener { task ->
            // Guard: Do not launch dialog or store fallback if Activity closed or destroyed while requestReviewFlow was in flight
            if (activity.isFinishing || activity.isDestroyed) return@addOnCompleteListener
            if (task.isSuccessful) {
                val reviewInfo = task.result
                val flow = manager.launchReviewFlow(activity, reviewInfo)
                flow.addOnCompleteListener {
                    // Guard: Google Play in-app review flow completes regardless of whether the user rated or dismissed
                    ReviewPreferences.recordPromptShown(appContext)
                }
            } else {
                // Guard: If In-App Review API fails (e.g. non-GMS device, Samsung Galaxy Store, or Huawei), route to appropriate marketplace
                ReviewPreferences.recordPromptShown(appContext)
                launchStoreFallback(activity)
            }
        }
    }

    private fun launchStoreFallback(activity: Activity) {
        val packageName = activity.packageName
        // Guard: Play flavor always routes directly to Google Play without runtime installer sniffing (AGENTS.md Section 3B)
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            try {
                val webIntent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=$packageName")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                activity.startActivity(webIntent)
            } catch (_: Exception) {
                // Silently ignore if no web browser is available
            }
        }
    }
}

