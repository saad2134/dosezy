/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.notifications.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.R
import com.example.dosezy.notifications.IntakeSafeguardManager
import com.example.dosezy.ui.components.mirrorInRtl
import com.example.dosezy.ui.theme.dosezyStrongBorder
import kotlinx.coroutines.delay

/**
 * Full-screen ADHD intake countdown shown inside the alarm (over lockscreen and other apps) right after the user
 * swipes Take while the Intake Countdown Safeguard is enabled. Offers "+1 Min", "Confirm Taken" and a Back button
 * that returns to the main app while the countdown keeps running in the background.
 */
@Composable
fun IntakeCountdownAlarmContent(
    state: IntakeSafeguardManager.IntakeCountdownState?,
    isDetailsMasked: Boolean,
    actionsEnabled: Boolean,
    onExtend: () -> Unit,
    onConfirm: () -> Unit,
    onBack: () -> Unit
) {
    // Guard: Hardware/system back mirrors the on-screen Back button (return to Home; countdown keeps running) instead of snoozing
    BackHandler(enabled = actionsEnabled) {
        onBack()
    }

    val targetTimestamp = state?.targetTimestamp ?: 0L
    var remainingMillis by remember(targetTimestamp) {
        mutableLongStateOf((targetTimestamp - System.currentTimeMillis()).coerceAtLeast(0L))
    }

    LaunchedEffect(targetTimestamp) {
        while (true) {
            val diff = (targetTimestamp - System.currentTimeMillis()).coerceAtLeast(0L)
            remainingMillis = diff
            if (diff <= 0L) break
            delay(250L)
        }
    }

    val totalDurationMillis = ((state?.totalDurationSeconds ?: 1) * 1000L).coerceAtLeast(1L)
    val progress = (remainingMillis.toFloat() / totalDurationMillis.toFloat()).coerceIn(0f, 1f)
    // Guard: Round up so the display reads 00:01 during the final second and only shows 00:00 once the re-alert is due
    val totalRemainingSec = (remainingMillis + 999L) / 1000L
    val formattedTime = String.format(java.util.Locale.US, "%02d:%02d", totalRemainingSec / 60, totalRemainingSec % 60)

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        // Guard: Support vertical scrolling and compact timer sizing so landscape, foldables, and large font scales never clip Confirm Taken (#120)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
        ) {
            val isCompactHeight = maxHeight < 580.dp
            val ringSize = if (isCompactHeight) 168.dp else 232.dp
            val ringStroke = if (isCompactHeight) 11.dp else 14.dp
            val timerFontSize = if (isCompactHeight) 42.sp else 54.sp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Top bar: Unified squircle Back action (both icon and label tappable)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = onBack,
                        enabled = actionsEnabled,
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = dosezyStrongBorder(),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ArrowBack,
                                contentDescription = stringResource(R.string.btn_back),
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .size(24.dp)
                                    .mirrorInRtl()
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.btn_back),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Middle: title + countdown ring
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        border = dosezyStrongBorder(),
                        modifier = Modifier.size(if (isCompactHeight) 48.dp else 56.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.HourglassTop,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(if (isCompactHeight) 26.dp else 32.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.notif_intake_in_progress_title),
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    // Guard: Never reveal medication names on a locked screen unless the profile allows lockscreen details (#HIPAA, #GDPR)
                    if (!isDetailsMasked && state != null && state.medicineName.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.notif_intake_in_progress_desc, state.medicineName),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(0.9f)
                        )
                    }

                    Spacer(modifier = Modifier.height(if (isCompactHeight) 18.dp else 28.dp))

                    Box(contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            progress = progress,
                            modifier = Modifier.size(ringSize),
                            strokeWidth = ringStroke,
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f)
                        )
                        Text(
                            text = formattedTime,
                            fontSize = timerFontSize,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.home_intake_time_remaining, formattedTime),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Bottom: large tremor-friendly actions
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FilledTonalButton(
                        onClick = onExtend,
                        enabled = actionsEnabled && state != null,
                        shape = RoundedCornerShape(16.dp),
                        border = dosezyStrongBorder(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 60.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.home_intake_extend),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Button(
                        onClick = onConfirm,
                        enabled = actionsEnabled && state != null,
                        shape = RoundedCornerShape(16.dp),
                        border = dosezyStrongBorder(color = MaterialTheme.colorScheme.onSurface),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 68.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.home_intake_confirm),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
