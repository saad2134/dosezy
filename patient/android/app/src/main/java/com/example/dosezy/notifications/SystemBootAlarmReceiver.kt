package com.example.dosezy.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Dedicated exported receiver strictly allowlisting OS boot, time/timezone, and exact-alarm
 * permission broadcasts so third-party apps cannot spoof internal medicine alarms or PRN triggers.
 */
class SystemBootAlarmReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "SystemBootAlarmReceiver"

        internal val ALLOWED_SYSTEM_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            "android.intent.action.QUICKBOOT_POWERON",
            Intent.ACTION_REBOOT,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_DATE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"
        )
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        // Guard: Ignore any spoofed or non-system action because MedicineAlarmReceiver is non-exported
        if (action !in ALLOWED_SYSTEM_ACTIONS) {
            Log.w(TAG, "Ignoring non-allowlisted action on exported receiver: $action")
            return
        }
        // Guard: Prevent accessing Credential-Encrypted Room/SharedPreferences while user storage is still locked on FBE API 24+ devices
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
            val userManager = context.getSystemService(Context.USER_SERVICE) as? android.os.UserManager
            if (userManager != null && !userManager.isUserUnlocked) {
                Log.w(TAG, "Deferring alarm reschedule because credential-encrypted storage is locked")
                return
            }
        }

        Log.d(TAG, "Received system broadcast action: $action - rescheduling all alarms")
        val pendingResult = try { goAsync() } catch (_: Exception) { null }
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = powerManager?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "Dosezy:RescheduleWakeLock"
        )
        try { wakeLock?.acquire(30 * 1000L) } catch (_: Exception) {}
        CoroutineScope(Dispatchers.IO).launch {
            try {
                MedicineAlarmReceiver.rescheduleAllAlarmsGlobal(context)
            } finally {
                try { wakeLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
                pendingResult?.finish()
            }
        }
    }
}
