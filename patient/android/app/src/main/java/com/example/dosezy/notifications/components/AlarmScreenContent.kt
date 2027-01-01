/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.notifications.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.dosezy.R
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.data.model.User
import com.example.dosezy.data.model.getLocalizedDosageDisplay
import com.example.dosezy.data.model.getLocalizedName
import com.example.dosezy.ui.components.MedicationNoteChip
import com.example.dosezy.ui.components.MedicationStockBadge
import com.example.dosezy.ui.components.SkipReasonDialog
import com.example.dosezy.ui.screens.MedicineImage
import com.example.dosezy.ui.theme.dosezyStrongBorder
import com.example.dosezy.utils.LocaleHelper
import com.example.dosezy.utils.TimeFormatUtils
import java.io.File
import java.time.LocalTime

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AlarmScreenContent(
    initialMedicineName: String,
    initialScheduledTime: String,
    initialSnoozeMinutes: Int = 10,
    medicinesList: List<Pair<ScheduleEntry, Medicine>>,
    user: User?,
    isLoaded: Boolean,
    isDarkTheme: Boolean,
    isDetailsMasked: Boolean = false,
    isIntakeReAlert: Boolean = false,
    slideResetTrigger: Int = 0,
    actionsEnabled: Boolean = true,
    onUnlockRequest: ((() -> Unit)?) -> Unit = {},
    onTakeAction: () -> Unit,
    onSnoozeAction: (Int) -> Unit,
    onSkipAction: (String) -> Unit
) {
    val context = LocalContext.current
    // Guard: Key dialog visibility on active cohort so an incoming onNewIntent alarm never inherits a prior alarm's open Skip dialog
    var showSkipReasonDialog by remember(medicinesList.map { it.first.entryId }, initialMedicineName) { mutableStateOf(false) }
    // Guard: Prioritize loaded user snooze preference, falling back to passed intent snooze duration to avoid 10m default flash (#113)
    val defaultSnooze = user?.snoozeDuration ?: initialSnoozeMinutes
    var selectedSnoozeMinutes by remember(user?.snoozeDuration, initialSnoozeMinutes) { mutableStateOf(defaultSnooze) }
    val snoozeOptions = remember(defaultSnooze) {
        (listOf(5, 10, 15, 30) + defaultSnooze).distinct().sorted()
    }

    // Guard: Intercept hardware/system back gesture to safely trigger personalized snooze with alert feedback
    BackHandler(enabled = actionsEnabled) {
        onSnoozeAction(selectedSnoozeMinutes)
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        // Guard: Switch to outer vertical scrolling on compact/landscape heights or large font scales so medication checklist and Snooze/Skip actions never clip (#8)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
        ) {
            val isCompactHeight = maxHeight < 620.dp
            Column(
                modifier = if (isCompactHeight) {
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 16.dp)
                } else {
                    Modifier
                        .fillMaxSize()
                        .padding(24.dp)
                },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
            // Top Section: Dosezy Branding, Profile Card & Scheduled Time
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                // Dosezy Branding Header
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(bottom = 10.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.loader_icon),
                        contentDescription = "Dosezy Logo",
                        modifier = Modifier.size(32.dp),
                        contentScale = ContentScale.Fit
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Dosezy",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 24.sp,
                            letterSpacing = 0.5.sp
                        ),
                        color = Color(0xFF1193D4)
                    )
                }

                // Profile Card with "Reminder for:"
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                    border = dosezyStrongBorder(color = MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth(0.92f)
                        .padding(bottom = 12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        com.example.dosezy.ui.components.ProfileAvatar(
                            profilePicPath = user?.profilePicPath,
                            avatarIcon = user?.avatarIcon,
                            avatarColor = user?.avatarColor,
                            fullName = user?.fullName.orEmpty(),
                            size = 48.dp,
                            cornerRadius = 14.dp,
                            contentDescription = "Profile Picture"
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.alarm_reminder_for),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Medium,
                                fontSize = 12.sp
                            )
                            Text(
                                text = user?.fullName ?: stringResource(R.string.profile),
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 19.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            // Guard: Use localized strings for age, gender, and profile fallback rather than hardcoded English " yrs" and "Medication Profile"
                            val currentUser = user
                            val detailsStr = when {
                                currentUser != null && currentUser.age > 0 -> {
                                    stringResource(R.string.profile_age_gender_format, currentUser.age, currentUser.gender.getLocalizedName())
                                }
                                currentUser != null -> {
                                    currentUser.gender.getLocalizedName()
                                }
                                else -> ""
                            }

                            Text(
                                text = if (detailsStr.isNotEmpty()) detailsStr else stringResource(R.string.profile),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFF1193D4),
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }

                // Guard: Format scheduled time prioritizing loaded entry time with user's preferred 12h/24h format and active locale
                val displayTime = remember(initialScheduledTime, medicinesList, user) {
                    val firstDt = medicinesList.firstOrNull()?.first?.scheduledDateTime
                    val tf = TimeFormatUtils.resolve(user?.timeFormat, context)
                    // Guard: Use alarm owner's profile language (and context for Android 13+ LocaleManager) rather than global app language
                    val userLang = user?.language ?: LocaleHelper.getSavedLanguage(context)
                    val activeLocale = LocaleHelper.getLocale(userLang, context)
                    if (firstDt != null) {
                        TimeFormatUtils.formatTime(firstDt, tf, activeLocale)
                    } else if (initialScheduledTime.isNotBlank()) {
                        initialScheduledTime
                    } else {
                        val now = LocalTime.now()
                        TimeFormatUtils.formatLocalTime(now, tf, activeLocale)
                    }
                }

                if (isIntakeReAlert) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        border = dosezyStrongBorder(color = MaterialTheme.colorScheme.error),
                        modifier = Modifier.padding(bottom = 8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.alarm_realert_badge),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }
                }

                Text(
                    text = if (isDetailsMasked) {
                        stringResource(R.string.notif_generic_lockscreen_reminder)
                    } else if (isIntakeReAlert) {
                        stringResource(R.string.notif_intake_realert_title)
                    } else if (medicinesList.size > 1) {
                        stringResource(R.string.alarm_medication_reminder_multi, medicinesList.size)
                    } else {
                        stringResource(R.string.alarm_medication_reminder)
                    },
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )

                if (isIntakeReAlert && !isDetailsMasked) {
                    Text(
                        text = stringResource(R.string.alarm_realert_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth(0.9f)
                            .padding(top = 4.dp, bottom = 4.dp)
                    )
                }

                // Enlarged Time with Alarm Icon
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Alarm,
                        contentDescription = null,
                        tint = Color(0xFF1193D4),
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = displayTime,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 26.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // Middle Section: Scrollable Medicines Checklist Region
            Column(
                modifier = if (isCompactHeight) {
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(vertical = 12.dp)
                        .verticalScroll(rememberScrollState())
                },
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (isDetailsMasked) {
                    val cardBgColor = if (isDarkTheme) Color(0xFF1A1D24) else MaterialTheme.colorScheme.surface
                    val cardBorder = dosezyStrongBorder()

                    Card(
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = cardBgColor),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                        border = cardBorder,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(Color(0xFF1193D4).copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = Color(0xFF1193D4),
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                            // Guard: Display dedicated privacy title instead of preferences toggle title when details are masked on lock screen (#143)
                            Text(
                                text = stringResource(R.string.alarm_lockscreen_privacy_title),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.alarm_lockscreen_details_hidden),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Button(
                                onClick = { onUnlockRequest(null) },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier.fillMaxWidth(0.88f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.LockOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.alarm_unlock_to_view_details),
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp
                                )
                            }
                        }
                    }
                } else if (medicinesList.isEmpty() && isLoaded) {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                        border = dosezyStrongBorder(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Medication,
                                contentDescription = null,
                                tint = Color(0xFF1193D4),
                                modifier = Modifier.size(32.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = initialMedicineName,
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                } else {
                    val cardBorder = dosezyStrongBorder()

                    medicinesList.forEach { (entry, med) ->
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                            border = cardBorder,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp)
                            ) {
                                // Medicine icon frame normalized with Schedule / Medicines UI
                                MedicineImage(
                                    imageUri = med.imageUri,
                                    pillShape = med.pillShape,
                                    pillColor = med.pillColor,
                                    modifier = Modifier.size(56.dp)
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    // Guard: Place medication note badge to the right of the name with FlowRow wrapping so long names/notes never clip
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = med.medicationName,
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.align(Alignment.CenterVertically)
                                        )
                                        if (!med.notes.isNullOrBlank()) {
                                            MedicationNoteChip(
                                                note = med.notes,
                                                maxLines = 3,
                                                modifier = Modifier.align(Alignment.CenterVertically)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    // Guard: Use localized dosage formatter and full scheduledDateTime for alarm checklist unit translation and phase fallback
                                    Text(
                                        text = med.getLocalizedDosageDisplay(entry.scheduledDateTime.toLocalTime(), entry.dosage, dateTime = entry.scheduledDateTime),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    med.currentStock?.let { stock ->
                                        val doseAmount = med.getStockDeductionAmount(entry.scheduledDateTime.toLocalTime(), entry.dosage, dateTime = entry.scheduledDateTime)
                                        MedicationStockBadge(
                                            currentStock = stock,
                                            doseAmount = doseAmount,
                                            refillThreshold = med.refillThreshold,
                                            isDarkTheme = isDarkTheme,
                                            modifier = Modifier.padding(top = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Section: Actions ("Take All" Green Primary & "Snooze" Orange Secondary)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val useSlideActions = user?.slideActionsEnabled != false

                if (useSlideActions) {
                    val slideTakeText = if (medicinesList.size > 1) {
                        stringResource(R.string.alarm_slide_to_take_all, medicinesList.size)
                    } else {
                        stringResource(R.string.alarm_slide_to_take)
                    }
                    // Guard: Mark as taken dragged left-to-right (slideToLeft = false) for natural affirmative gesture
                    SlideToConfirmButton(
                        text = slideTakeText,
                        icon = Icons.Default.Check,
                        trackColor = Color(0xFF10B981),
                        thumbColor = Color(0xFF10B981),
                        slideToLeft = false,
                        onConfirmed = { if (actionsEnabled) onTakeAction() },
                        resetKey = slideResetTrigger
                    )
                } else {
                    // Standard Tap Buttons when sliding is turned off in preferences
                    Button(
                        onClick = onTakeAction,
                        enabled = actionsEnabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        shape = RoundedCornerShape(18.dp),
                        border = dosezyStrongBorder(color = MaterialTheme.colorScheme.onSurface),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF10B981),
                            contentColor = Color.White
                        )
                    ) {
                        Icon(imageVector = Icons.Default.Check, contentDescription = null, tint = Color.White)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (medicinesList.size > 1) {
                                stringResource(R.string.alarm_take_all, medicinesList.size)
                            } else {
                                stringResource(R.string.alarm_take_medicine)
                            },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                            fontSize = 17.sp
                        )
                    }
                }

                // Guard: Dynamic snooze duration selector chips only shown when custom snooze popup preference is enabled
                if (user?.customSnoozePopupEnabled == true) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.alarm_snooze_duration_label),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            snoozeOptions.forEach { minutes ->
                                val isSelected = minutes == selectedSnoozeMinutes
                                Surface(
                                    onClick = { selectedSnoozeMinutes = minutes },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isSelected) Color(0xFFF59E0B) else if (isDarkTheme) Color(0xFF262A34) else MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface,
                                    border = if (isSelected) null else dosezyStrongBorder(),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = stringResource(R.string.snooze_duration_chip_format, minutes),
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (useSlideActions) {
                    val slideSnoozeText = stringResource(R.string.alarm_slide_to_snooze, selectedSnoozeMinutes)
                    // Guard: Snooze dragged right-to-left (slideToLeft = true)
                    SlideToConfirmButton(
                        text = slideSnoozeText,
                        icon = Icons.Default.Snooze,
                        trackColor = Color(0xFFF59E0B),
                        thumbColor = Color(0xFFF59E0B),
                        slideToLeft = true,
                        onConfirmed = { if (actionsEnabled) onSnoozeAction(selectedSnoozeMinutes) },
                        resetKey = slideResetTrigger
                    )
                } else {
                    Button(
                        onClick = { onSnoozeAction(selectedSnoozeMinutes) },
                        enabled = actionsEnabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        shape = RoundedCornerShape(18.dp),
                        border = dosezyStrongBorder(color = MaterialTheme.colorScheme.onSurface),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFF59E0B),
                            contentColor = Color.White
                        )
                    ) {
                        Icon(imageVector = Icons.Default.Snooze, contentDescription = null, tint = Color.White)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.alarm_snooze_format, selectedSnoozeMinutes),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                            fontSize = 17.sp
                        )
                    }
                }

                // Opt-in Skip Dose Button (Outlined)
                if (user?.allowDoseSkipping == true) {
                    OutlinedButton(
                        onClick = {
                            if (isDetailsMasked) {
                                onUnlockRequest { showSkipReasonDialog = true }
                            } else {
                                showSkipReasonDialog = true
                            }
                        },
                        enabled = actionsEnabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            contentColor = if (isDarkTheme) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        border = dosezyStrongBorder()
                    ) {
                        Icon(imageVector = Icons.Default.FastForward, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (medicinesList.size > 1) stringResource(R.string.alarm_skip_all, medicinesList.size) else stringResource(R.string.alarm_skip_medicine),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            fontSize = 17.sp
                        )
                    }
                }
            }
        }
        }
    }

    if (showSkipReasonDialog && actionsEnabled) {
        SkipReasonDialog(
            onConfirm = { reason ->
                showSkipReasonDialog = false
                onSkipAction(reason)
            },
            onDismiss = { showSkipReasonDialog = false }
        )
    }
}
