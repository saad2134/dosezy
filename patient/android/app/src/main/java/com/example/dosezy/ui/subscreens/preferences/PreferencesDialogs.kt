/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.subscreens.preferences

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.dosezy.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.example.dosezy.data.model.AlarmSound
import com.example.dosezy.data.model.Language
import com.example.dosezy.data.model.Theme
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.ui.components.SelectionDialog
import com.example.dosezy.utils.SoundUtils
import java.io.File

// Dialog Composable for Alarm Duration Selection
@Composable
fun AlarmDurationSelectionDialog(
    currentDuration: Int,
    onDurationSelected: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val options = listOf(
        0 to stringResource(R.string.alarm_duration_continuous),
        -1 to stringResource(R.string.alarm_duration_once),
        15 to stringResource(R.string.alarm_duration_15s),
        30 to stringResource(R.string.alarm_duration_30s),
        60 to stringResource(R.string.alarm_duration_1m),
        120 to stringResource(R.string.alarm_duration_2m),
        300 to stringResource(R.string.alarm_duration_5m)
    )

    SelectionDialog(
        title = stringResource(R.string.pref_alarm_duration_title),
        options = options.map { it.second to it.first },
        currentSelection = currentDuration,
        onOptionSelected = onDurationSelected,
        onDismiss = onDismiss
    )
}

// Dialog Composable for Alarm Sound Selection
@Composable
fun AlarmSoundSelectionDialog(
    currentSound: AlarmSound,
    customSoundTitle: String?,
    customSoundPath: String?,
    onSoundSelected: (AlarmSound, String?, String?) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var selectedSound by remember { mutableStateOf(currentSound) }
    var currentCustomPath by remember { mutableStateOf(customSoundPath) }
    var currentCustomTitle by remember { mutableStateOf(customSoundTitle) }

    var previewingSound by remember { mutableStateOf<AlarmSound?>(null) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var ringtone by remember { mutableStateOf<Ringtone?>(null) }

    fun stopAudio() {
        // Guard: Isolate stop() and release() so an IllegalStateException in stop() never skips releasing native MediaPlayer resources
        val activePlayer = mediaPlayer
        mediaPlayer = null
        if (activePlayer != null) {
            try {
                activePlayer.stop()
            } catch (_: Exception) {}
            try {
                activePlayer.release()
            } catch (_: Exception) {}
        }

        try {
            ringtone?.stop()
        } catch (_: Exception) {}
        ringtone = null
        previewingSound = null
    }

    fun playPreview(sound: AlarmSound, customPathToPlay: String? = null) {
        stopAudio()
        previewingSound = sound
        try {
            if (sound == AlarmSound.CUSTOM) {
                val path = customPathToPlay ?: currentCustomPath
                // Guard: Strip file:// prefix so File(cleanPath).exists() accurately validates audio preview and prevents silent failure (#BUG-AUDIO-FILE-URI)
                val cleanPath = path?.removePrefix("file://")
                if (!cleanPath.isNullOrEmpty() && File(cleanPath).exists()) {
                    var tempPlayer: MediaPlayer? = null
                    try {
                        tempPlayer = MediaPlayer().apply {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                                setAudioAttributes(
                                    AudioAttributes.Builder()
                                        .setUsage(AudioAttributes.USAGE_ALARM)
                                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                        .build()
                                )
                            } else {
                                @Suppress("DEPRECATION")
                                setAudioStreamType(android.media.AudioManager.STREAM_ALARM)
                            }
                            setDataSource(cleanPath)
                            setOnCompletionListener { player ->
                                try { player.release() } catch (_: Exception) {}
                                if (mediaPlayer === player) {
                                    mediaPlayer = null
                                }
                                previewingSound = null
                            }
                            prepare()
                            start()
                        }
                        mediaPlayer = tempPlayer
                    } catch (e: Exception) {
                        // Guard: Release native MediaPlayer instance if prepare() throws to prevent decoder leaks
                        try { tempPlayer?.release() } catch (_: Exception) {}
                        throw e
                    }
                } else {
                    previewingSound = null
                }
            } else if (sound.rawResId != null) {
                var afd: android.content.res.AssetFileDescriptor? = null
                var tempPlayer: MediaPlayer? = null
                try {
                    afd = context.resources.openRawResourceFd(sound.rawResId)
                    if (afd != null) {
                        tempPlayer = MediaPlayer().apply {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                                setAudioAttributes(
                                    AudioAttributes.Builder()
                                        .setUsage(AudioAttributes.USAGE_ALARM)
                                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                        .build()
                                )
                            } else {
                                @Suppress("DEPRECATION")
                                setAudioStreamType(android.media.AudioManager.STREAM_ALARM)
                            }
                            setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                            setOnCompletionListener { player ->
                                try { player.release() } catch (_: Exception) {}
                                if (mediaPlayer === player) {
                                    mediaPlayer = null
                                }
                                previewingSound = null
                            }
                            prepare()
                            start()
                        }
                        mediaPlayer = tempPlayer
                    }
                } catch (e: Exception) {
                    try { tempPlayer?.release() } catch (_: Exception) {}
                    throw e
                } finally {
                    // Guard: Always close AssetFileDescriptor even if prepare() fails
                    try { afd?.close() } catch (_: Exception) {}
                }
            } else {
                val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                val r = alarmUri?.let { RingtoneManager.getRingtone(context, it) }
                if (r == null) {
                    ringtone = null
                    previewingSound = null
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                        r.audioAttributes = AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    } else {
                        @Suppress("DEPRECATION")
                        r.streamType = android.media.AudioManager.STREAM_ALARM
                    }
                    ringtone = r
                    r.play()
                }
            }
        } catch (_: Exception) {
            previewingSound = null
        }
    }

    val scope = rememberCoroutineScope()
    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                // Guard: Copy picked audio streams on Dispatchers.IO so large files or cloud SAF providers never block Main thread
                val (savedFile, fileName) = withContext(Dispatchers.IO) {
                    SoundUtils.saveCustomAudio(context, uri)
                }
                if (savedFile != null) {
                    selectedSound = AlarmSound.CUSTOM
                    currentCustomPath = savedFile.absolutePath
                    currentCustomTitle = fileName
                    onSoundSelected(AlarmSound.CUSTOM, savedFile.absolutePath, fileName)
                    playPreview(AlarmSound.CUSTOM, savedFile.absolutePath)
                } else {
                    android.widget.Toast.makeText(
                        context,
                        context.getString(R.string.alarm_sound_custom_load_failed),
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            stopAudio()
        }
    }

    val sounds = listOf(
        AlarmSound.SYSTEM_DEFAULT,
        AlarmSound.GENTLE_CHIME,
        AlarmSound.MEDICAL_MARIMBA,
        AlarmSound.BRISK_PULSE,
        AlarmSound.CALM_BELL,
        AlarmSound.CUSTOM
    )

    fun launchAudioPicker() {
        try {
            audioPickerLauncher.launch("audio/*")
        } catch (e: Exception) {
            android.util.Log.e("AlarmSoundDialog", "No audio picker found", e)
            android.widget.Toast.makeText(context, R.string.err_cannot_open_link, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    AlertDialog(
        onDismissRequest = {
            stopAudio()
            onDismiss()
        },
        tonalElevation = 0.dp,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.pref_alarm_sound),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                sounds.forEach { sound ->
                    val isPlaying = previewingSound == sound
                    val isSelected = selectedSound == sound
                    val isCustom = sound == AlarmSound.CUSTOM

                    ListItem(
                        headlineContent = {
                            if (isCustom) {
                                Text(
                                    text = if (!currentCustomTitle.isNullOrBlank()) currentCustomTitle!! else stringResource(R.string.alarm_sound_custom),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                            } else {
                                Text(
                                    text = stringResource(sound.getTitleRes()),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        },
                        supportingContent = if (isCustom) {
                            {
                                Text(
                                    text = if (currentCustomPath != null) stringResource(R.string.alarm_sound_select_file) else stringResource(R.string.alarm_sound_no_file_selected),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else null,
                        leadingContent = {
                            RadioButton(
                                selected = isSelected,
                                onClick = {
                                    if (isCustom && currentCustomPath == null) {
                                        launchAudioPicker()
                                    } else {
                                        selectedSound = sound
                                        playPreview(sound)
                                        val pathToSend = if (sound == AlarmSound.CUSTOM) currentCustomPath else null
                                        val titleToSend = if (sound == AlarmSound.CUSTOM) currentCustomTitle else null
                                        onSoundSelected(sound, pathToSend, titleToSend)
                                    }
                                }
                            )
                        },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (isCustom) {
                                    IconButton(
                                        onClick = {
                                            launchAudioPicker()
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.FolderOpen,
                                            contentDescription = stringResource(R.string.alarm_sound_select_file),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                if (!isCustom || (isCustom && currentCustomPath != null)) {
                                    IconButton(
                                        onClick = {
                                            if (isPlaying) {
                                                stopAudio()
                                            } else {
                                                playPreview(sound)
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (isPlaying) Icons.Default.Stop else Icons.Default.VolumeUp,
                                            contentDescription = stringResource(R.string.alarm_sound_preview),
                                            tint = if (isPlaying) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        },
                        colors = ListItemDefaults.colors(
                            containerColor = Color.Transparent
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                if (isCustom && currentCustomPath == null) {
                                    launchAudioPicker()
                                } else {
                                    selectedSound = sound
                                    playPreview(sound)
                                    // Guard: Only send custom path and title when selecting CUSTOM sound to prevent passing stale custom metadata to preset selections
                                    val pathToSend = if (sound == AlarmSound.CUSTOM) currentCustomPath else null
                                    val titleToSend = if (sound == AlarmSound.CUSTOM) currentCustomTitle else null
                                    onSoundSelected(sound, pathToSend, titleToSend)
                                }
                            }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    stopAudio()
                    onDismiss()
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text(stringResource(R.string.close))
            }
        }
    )
}

// Dialog Composable for Theme Selection
@Composable
fun ThemeSelectionDialog(
    currentTheme: Theme,
    onThemeSelected: (Theme) -> Unit,
    onDismiss: () -> Unit
) {
    SelectionDialog(
        title = stringResource(R.string.pref_select_theme),
        options = listOf(
            stringResource(R.string.theme_system) to Theme.SYSTEM,
            stringResource(R.string.theme_light) to Theme.LIGHT,
            stringResource(R.string.theme_dark) to Theme.DARK
        ),
        currentSelection = currentTheme,
        onOptionSelected = onThemeSelected,
        onDismiss = onDismiss
    )
}

// Dialog Composable for Time Format Selection
@Composable
fun TimeFormatSelectionDialog(
    currentTimeFormat: TimeFormat,
    onTimeFormatSelected: (TimeFormat) -> Unit,
    onDismiss: () -> Unit
) {
    SelectionDialog(
        title = stringResource(R.string.pref_select_time_format),
        options = listOf(
            stringResource(R.string.system_default) to TimeFormat.SYSTEM,
            stringResource(R.string.time_format_12) to TimeFormat.HOUR_12,
            stringResource(R.string.time_format_24) to TimeFormat.HOUR_24
        ),
        currentSelection = currentTimeFormat,
        onOptionSelected = onTimeFormatSelected,
        onDismiss = onDismiss
    )
}

// Dialog Composable for Late After Selection
@Composable
fun LateAfterSelectionDialog(
    currentMinutes: Int,
    currentMissedMinutes: Int = 360,
    onMinutesSelected: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    // Guard: Support granular sub-hour and hour-based late thresholds while enforcing currentMissedMinutes ceiling (#119)
    val lateMinuteOptions = listOf(15, 30, 45, 60, 90, 120, 180, 240)
    val validOptions = lateMinuteOptions.filter { it < currentMissedMinutes }
    val optionStrings = validOptions.map { mins ->
        val label = if (mins < 60 || mins % 60 != 0) {
            stringResource(R.string.minutes_format, mins)
        } else {
            val hours = mins / 60
            if (hours == 1) stringResource(R.string.hour_format, hours) else stringResource(R.string.hours_format, hours)
        }
        label to mins
    }
    val effectiveSelection = if (currentMinutes in validOptions) currentMinutes else (validOptions.lastOrNull() ?: 180)
    SelectionDialog(
        title = stringResource(R.string.pref_late_after),
        options = optionStrings,
        currentSelection = effectiveSelection,
        onOptionSelected = onMinutesSelected,
        onDismiss = onDismiss
    )
}

// Dialog Composable for Missed After Selection
@Composable
fun MissedAfterSelectionDialog(
    currentMinutes: Int,
    currentLateMinutes: Int = 180,
    onMinutesSelected: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    // Guard: Support granular sub-hour and multi-hour missed thresholds while enforcing currentLateMinutes floor (#119)
    val missedMinuteOptions = listOf(30, 45, 60, 90, 120, 180, 240, 360, 480, 720)
    val validOptions = missedMinuteOptions.filter { it > currentLateMinutes }
    val optionStrings = validOptions.map { mins ->
        val label = if (mins < 60 || mins % 60 != 0) {
            stringResource(R.string.minutes_format, mins)
        } else {
            val hours = mins / 60
            if (hours == 1) stringResource(R.string.hour_format, hours) else stringResource(R.string.hours_format, hours)
        }
        label to mins
    }
    val effectiveSelection = if (currentMinutes in validOptions) currentMinutes else (validOptions.firstOrNull() ?: 360)
    SelectionDialog(
        title = stringResource(R.string.pref_mark_missed_after),
        options = optionStrings,
        currentSelection = effectiveSelection,
        onOptionSelected = onMinutesSelected,
        onDismiss = onDismiss
    )
}

// Dialog Composable for Language Selection
@Composable
fun LanguageSelectionDialog(
    currentLanguage: Language,
    onLanguageSelected: (Language) -> Unit,
    onDismiss: () -> Unit
) {
    val sysDefaultStr = stringResource(R.string.system_default)
    SelectionDialog(
        title = stringResource(R.string.select_language),
        options = listOf(
            sysDefaultStr to Language.SYSTEM,
            "English" to Language.ENGLISH,
            "Español (Spanish)" to Language.SPANISH,
            "हिन्दी (Hindi)" to Language.HINDI,
            "中文 (Chinese)" to Language.CHINESE,
            "Português (Portuguese)" to Language.PORTUGUESE,
            "العربية (Arabic)" to Language.ARABIC,
            "Français (French)" to Language.FRENCH,
            "Deutsch (German)" to Language.GERMAN,
            "日本語 (Japanese)" to Language.JAPANESE,
            "Русский (Russian)" to Language.RUSSIAN,
            "Italiano (Italian)" to Language.ITALIAN,
            "বাংলা (Bengali)" to Language.BENGALI
        ),
        currentSelection = currentLanguage,
        onOptionSelected = onLanguageSelected,
        onDismiss = onDismiss
    )
}

// Dialog Composable for Snooze Duration Selection
@Composable
fun SnoozeSelectionDialog(
    currentMinutes: Int,
    onMinutesSelected: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val options = listOf(5, 10, 15, 20, 30).map { mins ->
        stringResource(R.string.minutes_format, mins) to mins
    }
    SelectionDialog(
        title = stringResource(R.string.pref_select_snooze_duration),
        options = options,
        currentSelection = currentMinutes,
        onOptionSelected = onMinutesSelected,
        onDismiss = onDismiss
    )
}

// Guard: ADHD support intake safeguard duration picker dialog (options: 1, 2, 3, 5 minutes) (#104)
@Composable
fun IntakeDurationSelectionDialog(
    currentSeconds: Int,
    onDurationSelected: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val options = listOf(
        60 to stringResource(R.string.pref_intake_duration_format, 1),
        120 to stringResource(R.string.pref_intake_duration_format, 2),
        180 to stringResource(R.string.pref_intake_duration_format, 3),
        300 to stringResource(R.string.pref_intake_duration_format, 5)
    )

    SelectionDialog(
        title = stringResource(R.string.dialog_intake_duration_title),
        options = options.map { it.second to it.first },
        currentSelection = currentSeconds,
        onOptionSelected = onDurationSelected,
        onDismiss = onDismiss
    )
}

// Guard: Dialog Composable for Reminder Style Selection (Alarm vs Notification) (#111)
@Composable
fun ReminderTypeSelectionDialog(
    currentReminderType: com.example.dosezy.data.model.ReminderType,
    onReminderTypeSelected: (com.example.dosezy.data.model.ReminderType) -> Unit,
    onDismiss: () -> Unit
) {
    val options = listOf(
        stringResource(R.string.reminder_type_alarm) to com.example.dosezy.data.model.ReminderType.ALARM,
        stringResource(R.string.reminder_type_notification) to com.example.dosezy.data.model.ReminderType.NOTIFICATION
    )
    SelectionDialog(
        title = stringResource(R.string.pref_reminder_type_title),
        options = options,
        currentSelection = currentReminderType,
        onOptionSelected = onReminderTypeSelected,
        onDismiss = onDismiss
    )
}

// Guard: Weekend Days Selection Dialog (System, Sat-Sun, Fri-Sat) (#191)
@Composable
fun WeekendDaysSelectionDialog(
    currentWeekendDays: com.example.dosezy.data.model.WeekendDays,
    systemResolvedLabel: String,
    onWeekendDaysSelected: (com.example.dosezy.data.model.WeekendDays) -> Unit,
    onDismiss: () -> Unit
) {
    val options = listOf(
        "${stringResource(R.string.system_default)} ($systemResolvedLabel)" to com.example.dosezy.data.model.WeekendDays.SYSTEM,
        stringResource(R.string.weekend_days_sat_sun) to com.example.dosezy.data.model.WeekendDays.SAT_SUN,
        stringResource(R.string.weekend_days_fri_sat) to com.example.dosezy.data.model.WeekendDays.FRI_SAT
    )
    SelectionDialog(
        title = stringResource(R.string.pref_select_weekend_days),
        options = options,
        currentSelection = currentWeekendDays,
        onOptionSelected = onWeekendDaysSelected,
        onDismiss = onDismiss
    )
}

// Guard: Notification Icon Style selection dialog (Default Blue vs Monochrome White / Black) (#184)
@Composable
fun NotificationIconStyleSelectionDialog(
    currentStyle: com.example.dosezy.data.model.NotificationIconStyle,
    onStyleSelected: (com.example.dosezy.data.model.NotificationIconStyle) -> Unit,
    onDismiss: () -> Unit
) {
    val options = listOf(
        stringResource(R.string.notif_icon_style_default) to com.example.dosezy.data.model.NotificationIconStyle.DEFAULT,
        stringResource(R.string.notif_icon_style_white) to com.example.dosezy.data.model.NotificationIconStyle.MONOCHROME_WHITE,
        stringResource(R.string.notif_icon_style_black) to com.example.dosezy.data.model.NotificationIconStyle.MONOCHROME_BLACK
    )
    SelectionDialog(
        title = stringResource(R.string.pref_notification_icon_style_title),
        options = options,
        currentSelection = currentStyle,
        onOptionSelected = onStyleSelected,
        onDismiss = onDismiss
    )
}

/**
 * Confirmation dialog shown before resetting either all preferences ([section] == null)
 * or a single [PreferenceSection] to factory defaults (#170, Rule 12).
 */
@Composable
fun ResetPreferencesConfirmationDialog(
    section: PreferenceSection?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val sectionTitle = section?.let { stringResource(it.titleRes) }
    val title = if (sectionTitle == null) {
        stringResource(R.string.pref_reset_all_confirm_title)
    } else {
        stringResource(R.string.pref_reset_category_confirm_title, sectionTitle)
    }
    val message = if (sectionTitle == null) {
        stringResource(R.string.pref_reset_all_confirm_msg)
    } else {
        stringResource(R.string.pref_reset_category_confirm_msg, sectionTitle)
    }

    // Guard: Require 5-second safety countdown for full Reset All Preferences matching Permanent Delete
    val requiresCountdown = section == null
    var resetCountdown by androidx.compose.runtime.remember(section) {
        androidx.compose.runtime.mutableStateOf(if (requiresCountdown) 5 else 0)
    }
    androidx.compose.runtime.LaunchedEffect(section) {
        if (requiresCountdown) {
            resetCountdown = 5
            while (resetCountdown > 0) {
                kotlinx.coroutines.delay(1000L)
                resetCountdown--
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        tonalElevation = 0.dp,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(24.dp), // Guard: Strict squircle geometry (Rule 12)
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = resetCountdown == 0,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                    disabledContainerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.4f),
                    disabledContentColor = MaterialTheme.colorScheme.onError.copy(alpha = 0.7f)
                )
            ) {
                Text(
                    text = if (resetCountdown > 0) {
                        "${stringResource(R.string.pref_reset_confirm_btn)} (${resetCountdown}s)"
                    } else {
                        stringResource(R.string.pref_reset_confirm_btn)
                    },
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        dismissButton = {
            com.example.dosezy.ui.components.DialogCancelButton(onClick = onDismiss)
        }
    )
}

