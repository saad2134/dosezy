package com.example.dosezy.notifications

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.PowerManager
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import com.example.dosezy.data.model.AlarmSound
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

object AlarmAudioPlayer {
    private const val TAG = "AlarmAudioPlayer"
    private var mediaPlayer: MediaPlayer? = null
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var autoSilenceJob: Job? = null
    private var audioManager: android.media.AudioManager? = null
    private var audioFocusRequest: android.media.AudioFocusRequest? = null
    private var activeSound: AlarmSound? = null
    private var activeCustomPath: String? = null
    private var isHapticLoopActive: Boolean = false
    // Guard: Monotonic playback generation prevents stale Main-thread autoSilenceJob or OnCompletionListener callbacks from stopping a newly started session
    @Volatile
    private var playbackGeneration: Long = 0L
    private val scope = CoroutineScope(Dispatchers.Main)

    @Synchronized
    fun isPlaying(): Boolean {
        val mpPlaying = try { mediaPlayer?.isPlaying == true } catch (_: Exception) { false }
        val rtPlaying = try { ringtone?.isPlaying == true } catch (_: Exception) { false }
        return mpPlaying || rtPlaying
    }

    @Synchronized
    fun play(
        context: Context,
        sound: AlarmSound,
        customPath: String? = null,
        autoSilenceSeconds: Int = 0
    ) {
        val normalizedCustomPath = customPath?.removePrefix("file://")
        // Guard: Switch audio stream when an incoming overlapping alarm targets a different sound or custom track
        val isDifferentSource = activeSound != null && (
            sound != activeSound ||
            (sound == AlarmSound.CUSTOM && normalizedCustomPath != activeCustomPath)
        )
        if (isPlaying() && !isDifferentSource) {
            Log.d(TAG, "Alarm sound is already playing, refreshing auto-silence timeout if needed")
            val sessionGeneration = ++playbackGeneration
            if (autoSilenceSeconds > 0) {
                // Guard: Re-acquire WakeLock and upgrade single-play players to looping without OnCompletionListener so timed overlapping alarms are not cut short
                try {
                    wakeLock?.let { if (it.isHeld) it.release() }
                    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                    wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Dosezy:AlarmAudioWakeLock")?.apply {
                        acquire(((autoSilenceSeconds + 30) * 1000L).coerceAtLeast(30_000L))
                    }
                } catch (_: Exception) {}
                try {
                    mediaPlayer?.let { player ->
                        if (!player.isLooping) {
                            player.isLooping = true
                            player.setOnCompletionListener(null)
                        }
                    }
                } catch (_: Exception) {}
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    try {
                        ringtone?.let { rt ->
                            if (!rt.isLooping) {
                                rt.isLooping = true
                            }
                        }
                    } catch (_: Exception) {}
                }
                if (!isHapticLoopActive) {
                    // Guard: Upgrade non-repeating haptic pulse from an active single-play session to looping vibration (#BUG-HAPTIC-UPGRADE)
                    startVibration(context, repeat = true)
                }
                autoSilenceJob?.cancel()
                autoSilenceJob = scope.launch {
                    delay(autoSilenceSeconds * 1000L)
                    if (isActive) {
                        Log.d(TAG, "Auto-silencing alarm after $autoSilenceSeconds seconds")
                        // Guard: Stop audio/vibration only if this timeout still matches the active playback session
                        stopIfGenerationMatches(sessionGeneration)
                    }
                }
            } else if (autoSilenceSeconds == 0) {
                // Guard: Upgrade player to continuous looping, detach single-play listener, and extend WakeLock to 10 minutes
                autoSilenceJob?.cancel()
                autoSilenceJob = null
                try {
                    wakeLock?.let { if (it.isHeld) it.release() }
                    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                    wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Dosezy:AlarmAudioWakeLock")?.apply {
                        acquire(10 * 60 * 1000L)
                    }
                } catch (_: Exception) {}
                try {
                    mediaPlayer?.let { player ->
                        if (!player.isLooping) {
                            player.isLooping = true
                            player.setOnCompletionListener(null)
                        }
                    }
                } catch (_: Exception) {}
                // Guard: Upgrade fallback Ringtone player to continuous looping on Android P+ (API 28+) so fallback audio does not prematurely silence
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    try {
                        ringtone?.let { rt ->
                            if (!rt.isLooping) {
                                rt.isLooping = true
                            }
                        }
                    } catch (_: Exception) {}
                }
                if (!isHapticLoopActive) {
                    // Guard: Upgrade single-play vibration to repeating haptics when continuous alarm arrives mid-playback (#BUG-HAPTIC-UPGRADE)
                    startVibration(context, repeat = true)
                }
            } else if (autoSilenceSeconds == -1) {
                if (isHapticLoopActive) {
                    startVibration(context, repeat = false)
                }
                // Guard: Configure single-play mode on active players if incoming alarm specifies single play (-1)
                try {
                    mediaPlayer?.let { player ->
                        if (player.isLooping) {
                            player.isLooping = false
                            player.setOnCompletionListener { stopIfGenerationMatches(sessionGeneration) }
                        }
                    }
                } catch (_: Exception) {}
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    try {
                        ringtone?.let { rt ->
                            if (rt.isLooping) {
                                rt.isLooping = false
                            }
                        }
                    } catch (_: Exception) {}
                }
                // Guard: Refresh single-play timeout watchdog if incoming alarm specifies single play
                if (!isHapticLoopActive) {
                    // Guard: Upgrade non-repeating haptic pulse from an active single-play session to looping vibration (#BUG-HAPTIC-UPGRADE)
                    startVibration(context, repeat = true)
                }
                autoSilenceJob?.cancel()
                autoSilenceJob = scope.launch {
                    var elapsed = 0L
                    while (isActive && isPlaying() && elapsed < 30_000L) {
                        delay(500L)
                        elapsed += 500L
                    }
                    if (isActive) {
                        Log.d(TAG, "Single-play alarm completed or timed out after $elapsed ms")
                        // Guard: Stop audio/vibration only if this watchdog still owns the active playback generation
                        stopIfGenerationMatches(sessionGeneration)
                    }
                }
            }
            return
        }

        stop()

        val sessionGeneration = ++playbackGeneration
        activeSound = sound
        activeCustomPath = normalizedCustomPath

        val shouldLoop = autoSilenceSeconds != -1

        try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            val lockDuration = when {
                autoSilenceSeconds > 0 -> (autoSilenceSeconds + 30) * 1000L
                autoSilenceSeconds == -1 -> 60 * 1000L
                else -> 10 * 60 * 1000L
            }
            wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Dosezy:AlarmAudioWakeLock")?.apply {
                acquire(lockDuration)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error acquiring audio wakelock", e)
        }

        startVibration(context, repeat = shouldLoop)

        // Guard: Request transient audio focus so external media (e.g. music/podcasts) pauses or ducks during alarm audio (#BUG-AUDIO-FOCUS)
        try {
            val am = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
            audioManager = am
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val playbackAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val focusReq = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(playbackAttributes)
                    .setOnAudioFocusChangeListener { /* Alarms ignore external focus changes */ }
                    .build()
                audioFocusRequest = focusReq
                am?.requestAudioFocus(focusReq)
            } else {
                @Suppress("DEPRECATION")
                am?.requestAudioFocus(
                    null,
                    android.media.AudioManager.STREAM_ALARM,
                    android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error requesting audio focus for alarm", e)
        }

        var playbackStarted = false

        // 1. Try Custom Sound if configured
        // Guard: Strip file:// prefix so File(cleanPath).exists() accurately validates custom alarm sounds and prevents silent fallback (#BUG-AUDIO-FILE-URI)
        val cleanCustomPath = customPath?.removePrefix("file://")
        if (sound == AlarmSound.CUSTOM && !cleanCustomPath.isNullOrEmpty() && File(cleanCustomPath).exists()) {
            try {
                Log.d(TAG, "Attempting custom alarm sound from: $cleanCustomPath")
                mediaPlayer = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    setDataSource(cleanCustomPath)
                    isLooping = shouldLoop
                    if (!shouldLoop) {
                        setOnCompletionListener {
                            Log.d(TAG, "Single-play custom audio finished")
                            stopIfGenerationMatches(sessionGeneration)
                        }
                    }
                    prepare()
                    start()
                }
                playbackStarted = true
            } catch (e: Exception) {
                Log.e(TAG, "Custom audio playback failed, falling back to default alarm", e)
                try { mediaPlayer?.release() } catch (_: Exception) {}
                mediaPlayer = null
            }
        }

        // 2. Try Raw Resource Sound if configured
        if (!playbackStarted && sound.rawResId != null) {
            var afd: android.content.res.AssetFileDescriptor? = null
            try {
                Log.d(TAG, "Attempting raw resource alarm sound: ${sound.name}")
                afd = context.resources.openRawResourceFd(sound.rawResId)
                if (afd != null) {
                    mediaPlayer = MediaPlayer().apply {
                        setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ALARM)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                        setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                        isLooping = shouldLoop
                        if (!shouldLoop) {
                            setOnCompletionListener {
                                Log.d(TAG, "Single-play raw audio finished")
                                stopIfGenerationMatches(sessionGeneration)
                            }
                        }
                        prepare()
                        start()
                    }
                    playbackStarted = true
                }
            } catch (e: Exception) {
                Log.e(TAG, "Raw resource playback failed, falling back to default alarm", e)
                try { mediaPlayer?.release() } catch (_: Exception) {}
                mediaPlayer = null
            } finally {
                // Guard: Always close AssetFileDescriptor in finally even if prepare() throws to prevent native FD leaks
                try { afd?.close() } catch (_: Exception) {}
            }
        }

        // 3. Fallback: Always play system default alarm ringtone (never silent!)
        if (!playbackStarted) {
            try {
                Log.d(TAG, "Playing default system alarm ringtone")
                val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                var started = false
                try {
                    mediaPlayer = MediaPlayer().apply {
                        setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ALARM)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                        setDataSource(context, alarmUri)
                        isLooping = shouldLoop
                        if (!shouldLoop) {
                            setOnCompletionListener {
                                Log.d(TAG, "Single-play fallback ringtone finished")
                                stopIfGenerationMatches(sessionGeneration)
                            }
                        }
                        prepare()
                        start()
                    }
                    started = true
                } catch (e: Exception) {
                    Log.w(TAG, "MediaPlayer failed for default ringtone URI, falling back to RingtoneManager", e)
                    // Guard: Release and nullify failed MediaPlayer instance to prevent leaking native audio sink and hardware decoders upon RingtoneManager fallback
                    try { mediaPlayer?.release() } catch (_: Exception) {}
                    mediaPlayer = null
                }

                if (!started) {
                    ringtone = RingtoneManager.getRingtone(context.applicationContext, alarmUri)?.apply {
                        audioAttributes = AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            isLooping = shouldLoop
                        }
                        play()
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error starting fallback default ringtone", e)
            }
        }

        if (autoSilenceSeconds == -1) {
            autoSilenceJob?.cancel()
            autoSilenceJob = scope.launch {
                if (!isPlaying()) {
                    // Guard: Allow 1s single-play vibration to finish then clean up WakeLock, vibration, and audio focus if no audio player started
                    delay(1_000L)
                    if (isActive) {
                        stopIfGenerationMatches(sessionGeneration)
                    }
                    return@launch
                }
                var elapsed = 0L
                while (isActive && isPlaying() && elapsed < 30_000L) {
                    delay(500L)
                    elapsed += 500L
                }
                if (isActive) {
                    Log.d(TAG, "Single-play alarm completed or timed out after $elapsed ms")
                    // Guard: Stop audio/vibration only if generation still matches active session
                    stopIfGenerationMatches(sessionGeneration)
                }
            }
        } else if (autoSilenceSeconds > 0) {
            autoSilenceJob?.cancel()
            autoSilenceJob = scope.launch {
                delay(autoSilenceSeconds * 1000L)
                if (isActive) {
                    Log.d(TAG, "Auto-silencing alarm after $autoSilenceSeconds seconds")
                    // Guard: Stop audio/vibration only if generation still matches active session
                    stopIfGenerationMatches(sessionGeneration)
                }
            }
        } else if (!isPlaying()) {
            // Guard: Cap haptic-only fallback at 60s when system default alarm URI is null so vibration and WakeLock never leak infinitely (#BUG-NULL-RINGTONE-LEAK)
            autoSilenceJob?.cancel()
            autoSilenceJob = scope.launch {
                delay(60_000L)
                if (isActive) {
                    stopIfGenerationMatches(sessionGeneration)
                }
            }
        }
    }

    @Synchronized
    fun startVibration(context: Context, repeat: Boolean = true) {
        isHapticLoopActive = repeat
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vibrator = vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            val pattern = longArrayOf(0, 1000, 1000)
            val repeatIndex = if (repeat) 0 else -1
            // Guard: Specify USAGE_ALARM AudioAttributes across all API 24+ devices so DND mode does not suppress medication alarm vibrations on Android 7.0/7.1
            val audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                // Guard: vibrate(VibrationEffect, AudioAttributes) deprecated in API 33+ but required for API 26-32 alarm audio attributes
                @Suppress("DEPRECATION")
                vibrator?.vibrate(android.os.VibrationEffect.createWaveform(pattern, repeatIndex), audioAttributes)
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(pattern, repeatIndex, audioAttributes)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error starting vibration", e)
        }
    }

    @Synchronized
    internal fun stopIfGenerationMatches(expectedGeneration: Long) {
        if (playbackGeneration == expectedGeneration) {
            stop()
        }
    }

    @Synchronized
    fun stop() {
        playbackGeneration++
        autoSilenceJob?.cancel()
        autoSilenceJob = null
        activeSound = null
        activeCustomPath = null
        isHapticLoopActive = false

        // Guard: Catch and release MediaPlayer independently so an IllegalStateException during isPlaying or stop does not leak native mediaserver decoders
        mediaPlayer?.let { player ->
            try {
                if (player.isPlaying) player.stop()
            } catch (_: Exception) {}
            try {
                player.release()
            } catch (_: Exception) {}
        }
        mediaPlayer = null

        // Guard: Call stop() unconditionally on fallback Ringtone to prevent stranded playback if isPlaying returns false or throws during lockscreen transitions (#BUG-ALARM-SCREAMING-LOCKSCREEN)
        try {
            ringtone?.stop()
        } catch (_: Exception) {}
        ringtone = null

        try {
            vibrator?.cancel()
        } catch (_: Exception) {}
        vibrator = null

        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {}
        wakeLock = null

        abandonAudioFocus()
    }

    private fun abandonAudioFocus() {
        // Guard: Abandon audio focus so external media players can resume playback
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { focusReq ->
                    audioManager?.abandonAudioFocusRequest(focusReq)
                }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                audioManager?.abandonAudioFocus(null)
            }
        } catch (_: Exception) {}
        audioManager = null
    }
}
