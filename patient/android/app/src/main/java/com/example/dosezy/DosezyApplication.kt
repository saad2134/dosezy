package com.example.dosezy

import android.app.Application
import android.os.Build
import android.util.Log
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.dosezy.notifications.MedicineNotificationManager
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class DosezyApplication : Application(), ImageLoaderFactory
{

    companion object {
        // Guard: Install uncaught exception handler once at Application scope so repeated Activity recreations never chain or leak Activity instances (#3)
        private val uncaughtHandlerInstalled = java.util.concurrent.atomic.AtomicBoolean(false)
    }

    override fun onCreate() {
        super.onCreate()
        Log.d("DosezyApp", "Application onCreate called")

        if (uncaughtHandlerInstalled.compareAndSet(false, true)) {
            val appCtx = applicationContext
            val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                val isLocaleOrFormatError = throwable is java.util.MissingFormatArgumentException ||
                    throwable is java.util.UnknownFormatConversionException ||
                    throwable is android.content.res.Resources.NotFoundException ||
                    throwable.cause is java.util.MissingFormatArgumentException ||
                    throwable.cause is java.util.UnknownFormatConversionException

                if (isLocaleOrFormatError) {
                    try {
                        appCtx.getSharedPreferences("app_prefs", MODE_PRIVATE)
                            .edit()
                            .putString("selected_language", com.example.dosezy.data.model.Language.SYSTEM.name)
                            .commit()
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            appCtx.getSystemService(android.app.LocaleManager::class.java)?.applicationLocales =
                                android.os.LocaleList.getEmptyLocaleList()
                        }
                        androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(
                            androidx.core.os.LocaleListCompat.getEmptyLocaleList()
                        )
                    } catch (_: Throwable) {}
                }
                defaultHandler?.uncaughtException(thread, throwable)
            }
        }

        // Initialize anything that might crash here
        try {
            // trigger database initialization
            // reveal any Room database issues
        } catch (e: Exception) {
            Log.e("DosezyApp", "Error during initialization", e)
        }

        // Ensure all required notification channels exist from app startup
        com.example.dosezy.notifications.MedicineAlarmReceiver.createNotificationChannels(this)

        // Guard: Synchronously restore active countdown UI state from SharedPreferences without Main-thread SQLite I/O; offload AlarmManager/notification/boot rescheduling to background IO
        com.example.dosezy.notifications.IntakeSafeguardManager.restoreInMemoryStateIfActive(this)

        // Guard: Run safeguard AlarmManager restoration and global startup reschedule on IO without blocking Main thread; boot receivers cancel startupRecoveryJob if triggered concurrently
        com.example.dosezy.notifications.MedicineAlarmReceiver.startupRecoveryJob?.cancel()
        com.example.dosezy.notifications.MedicineAlarmReceiver.startupRecoveryJob = CoroutineScope(Dispatchers.IO).launch {
            com.example.dosezy.notifications.IntakeSafeguardManager.initialize(this@DosezyApplication)
            medicineNotificationManager.rescheduleAllAlarmsForAllUsers().join()
        }
        // Guard: Register runtime ACTION_DATE_CHANGED receiver cleanly (static manifest DATE_CHANGED is blocked on API 26+) so active sessions refresh midnight schedules and widgets
        try {
            val dateChangedReceiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(ctx: android.content.Context, intent: android.content.Intent?) {
                    if (intent?.action == android.content.Intent.ACTION_DATE_CHANGED) {
                        CoroutineScope(Dispatchers.IO).launch {
                            try {
                                com.example.dosezy.notifications.MedicineAlarmReceiver.rescheduleAllAlarmsGlobal(this@DosezyApplication)
                            } catch (_: Exception) {}
                        }
                    }
                }
            }
            androidx.core.content.ContextCompat.registerReceiver(
                this,
                dateChangedReceiver,
                android.content.IntentFilter(android.content.Intent.ACTION_DATE_CHANGED),
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
            )
        } catch (_: Exception) {}
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // Guard: Refresh home widgets dynamically on night mode or locale changes instead of relying on blocked API 26+ static manifest CONFIGURATION_CHANGED
        try {
            com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgets(this)
        } catch (_: Exception) {}
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(50 * 1024 * 1024)
                    .build()
            }
            .crossfade(true)
            // Guard: Respect cache headers enables conditional HTTP validation (ETag) to dynamically update avatars when changed on remote (#152)
            .respectCacheHeaders(true)
            .build()
    }

    @Inject
    lateinit var medicineNotificationManager: MedicineNotificationManager // UPDATED

}