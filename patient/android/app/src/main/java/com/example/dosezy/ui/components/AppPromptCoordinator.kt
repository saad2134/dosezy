/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.components

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.dosezy.R
import com.example.dosezy.data.model.User
import com.example.dosezy.data.preferences.UserPreferencesDataStore
import com.example.dosezy.utils.NotificationUtils
import com.example.dosezy.utils.StorageUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Coordinates system permissions, storage warnings, and optimization exemption prompts.
 * Decouples onboarding and permission dialog orchestrations from the host activity.
 */
@Composable
fun AppPromptCoordinator(
    currentUser: User?,
    preferencesDataStore: UserPreferencesDataStore? = null
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val prefsStore = remember(preferencesDataStore, context) {
        preferencesDataStore ?: UserPreferencesDataStore(context)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = {}
    )

    var showBatteryPrompt by remember { mutableStateOf(false) }
    var showOverlayPrompt by remember { mutableStateOf(false) }
    var showFullScreenIntentPrompt by remember { mutableStateOf(false) }
    var showLowStorageDialog by remember { mutableStateOf(false) }
    var hasDismissedLowStorageSession by rememberSaveable { mutableStateOf(false) }
    var hasPromptedNotificationsSession by rememberSaveable { mutableStateOf(false) }

    // Guard: Key on userId and showLowStorageDialog so toggling Room prefs never restarts prompts; track hasDismissedLowStorageSession to avoid infinite re-open loop (#BUG-LOW-STORAGE-LOOP)
    LaunchedEffect(currentUser?.userId, showLowStorageDialog) {
        if (currentUser == null) return@LaunchedEffect
        val criticallyLow = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            StorageUtils.isStorageCriticallyLow(context)
        }
        if (criticallyLow && !showLowStorageDialog && !hasDismissedLowStorageSession) {
            showLowStorageDialog = true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasPromptedNotificationsSession &&
            !NotificationUtils.hasNotificationPermission(context)
        ) {
            hasPromptedNotificationsSession = true
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (!showLowStorageDialog && !criticallyLow) {
            // Guard: Read initial DataStore values via .first() so cold-start composition does not evaluate stale defaults before DataStore loads
            val dsBatteryDismissed = try { prefsStore.batteryPromptDismissedFlow.first() } catch (_: Exception) { false }
            val dsBatteryDismissedAt = try { prefsStore.batteryPromptDismissedAtFlow.first() } catch (_: Exception) { 0L }
            val dsOverlayDismissed = try { prefsStore.overlayPromptDismissedFlow.first() } catch (_: Exception) { false }

            // Guard: Check legacy SharedPreferences as immediate synchronous fallback
            val legacyBatteryDismissed = try {
                context.getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
                    .getBoolean("battery_prompt_dismissed", false)
            } catch (_: Exception) { false }

            val legacyBatteryDismissedAt = try {
                context.getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
                    .getLong("battery_prompt_dismissed_at", 0L)
            } catch (_: Exception) { 0L }

            var effectiveDismissedAt = maxOf(dsBatteryDismissedAt, legacyBatteryDismissedAt)
            val now = System.currentTimeMillis()
            val cooldownDurationMs = 7L * 24L * 60L * 60L * 1000L // 7 days cooldown

            // Guard: Migrate DataStore/legacy boolean dismissal to 7-day cooldown and apply immediately so upgrade launch does not re-prompt (#150, #163)
            if ((dsBatteryDismissed || legacyBatteryDismissed) && effectiveDismissedAt == 0L) {
                effectiveDismissedAt = now
                coroutineScope.launch {
                    prefsStore.setBatteryPromptDismissed(false)
                    prefsStore.setBatteryPromptDismissedAt(now)
                }
            }

            val isWithinCooldown = effectiveDismissedAt > 0L && (now - effectiveDismissedAt) < cooldownDurationMs

            if (!isWithinCooldown && !NotificationUtils.isIgnoringBatteryOptimizations(context)) {
                delay(1200)
                showBatteryPrompt = true
            } else if (com.example.dosezy.BuildConfig.SUPPORTS_OVERLAY_PERMISSION && !NotificationUtils.canDrawOverlays(context)) {
                val legacyOverlayDismissed = try {
                    context.getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
                        .getBoolean("overlay_prompt_dismissed", false)
                } catch (_: Exception) { false }

                val isOverlayDismissed = dsOverlayDismissed || legacyOverlayDismissed
                if (!isOverlayDismissed) {
                    delay(1200)
                    showOverlayPrompt = true
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                !NotificationUtils.canUseFullScreenIntent(context)
            ) {
                // Guard: Android 14+ disables USE_FULL_SCREEN_INTENT by default for sideloaded or non-pregranted installs; guide user once to Special App Access
                val isFullScreenPromptDismissed = try {
                    context.getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
                        .getBoolean("fullscreen_prompt_dismissed", false)
                } catch (_: Exception) { false }
                if (!isFullScreenPromptDismissed) {
                    delay(1200)
                    showFullScreenIntentPrompt = true
                }
            }
        }
    }

    if (showBatteryPrompt) {
        AlertDialog(
            onDismissRequest = {
                // Guard: Defer prompt for 7 days instead of permanently hiding on dismiss (#150)
                coroutineScope.launch { prefsStore.setBatteryPromptDismissedAt(System.currentTimeMillis()) }
                showBatteryPrompt = false
            },
            title = {
                Text(
                    text = stringResource(R.string.notif_bg_title),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.notif_bg_desc),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        // Guard: Record dismissal timestamp for cooldown in case user does not toggle setting in system (#150)
                        coroutineScope.launch { prefsStore.setBatteryPromptDismissedAt(System.currentTimeMillis()) }
                        showBatteryPrompt = false
                        NotificationUtils.requestBatteryOptimizationExemption(context)
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Text(
                        text = stringResource(R.string.dialog_allow),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                DialogCancelButton(
                    text = stringResource(R.string.dialog_later),
                    onClick = {
                        // Guard: Defer prompt for 7 days instead of permanently hiding on Later (#150)
                        coroutineScope.launch { prefsStore.setBatteryPromptDismissedAt(System.currentTimeMillis()) }
                        showBatteryPrompt = false
                    }
                )
            },
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 0.dp,
            containerColor = MaterialTheme.colorScheme.surface
        )
    }

    if (showOverlayPrompt) {
        AlertDialog(
            onDismissRequest = {
                // Guard: Persist overlay dismissal even when dismissed via back press or outside tap
                coroutineScope.launch { prefsStore.setOverlayPromptDismissed(true) }
                showOverlayPrompt = false
            },
            title = {
                Text(
                    text = stringResource(R.string.notif_overlay_prompt_title),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.notif_overlay_prompt_desc),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        coroutineScope.launch { prefsStore.setOverlayPromptDismissed(true) }
                        showOverlayPrompt = false
                        NotificationUtils.requestOverlayPermission(context)
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Text(
                        text = stringResource(R.string.dialog_enable),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                DialogCancelButton(
                    text = stringResource(R.string.dialog_later),
                    onClick = {
                        coroutineScope.launch { prefsStore.setOverlayPromptDismissed(true) }
                        showOverlayPrompt = false
                    }
                )
            },
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 0.dp,
            containerColor = MaterialTheme.colorScheme.surface
        )
    }

    if (showFullScreenIntentPrompt) {
        AlertDialog(
            onDismissRequest = {
                try {
                    context.getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
                        .edit().putBoolean("fullscreen_prompt_dismissed", true).apply()
                } catch (_: Exception) {}
                showFullScreenIntentPrompt = false
            },
            title = {
                Text(
                    text = stringResource(R.string.notif_fullscreen_title),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.notif_fullscreen_desc),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        try {
                            context.getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
                                .edit().putBoolean("fullscreen_prompt_dismissed", true).apply()
                        } catch (_: Exception) {}
                        showFullScreenIntentPrompt = false
                        NotificationUtils.requestFullScreenIntentPermission(context)
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Text(
                        text = stringResource(R.string.dialog_enable),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                DialogCancelButton(
                    text = stringResource(R.string.dialog_later),
                    onClick = {
                        try {
                            context.getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
                                .edit().putBoolean("fullscreen_prompt_dismissed", true).apply()
                        } catch (_: Exception) {}
                        showFullScreenIntentPrompt = false
                    }
                )
            },
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 0.dp,
            containerColor = MaterialTheme.colorScheme.surface
        )
    }

    if (showLowStorageDialog) {
        LowStorageDialog(
            onDismiss = {
                hasDismissedLowStorageSession = true
                showLowStorageDialog = false
            }
        )
    }
}
