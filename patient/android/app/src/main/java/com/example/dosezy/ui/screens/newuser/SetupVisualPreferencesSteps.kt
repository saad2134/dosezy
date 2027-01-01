/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.screens.newuser

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Swipe
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.dosezy.R
import com.example.dosezy.data.model.ReminderType
import com.example.dosezy.data.model.Theme
import com.example.dosezy.data.model.User
import com.example.dosezy.ui.components.AppSwitch
import com.example.dosezy.ui.components.NotificationStatus
import com.example.dosezy.ui.components.NotificationStatusItem
import com.example.dosezy.ui.components.createNotificationStatuses
import com.example.dosezy.ui.theme.LocalStrongBorders
import com.example.dosezy.ui.theme.dosezyStrongBorder
import kotlinx.coroutines.delay

/**
 * Step 4: Explains how Dosezy alarms work with live visual comparison between Full-Screen Alarms
 * and Standard Notifications, Lock Screen privacy preview, and OS permission reliability checks (#162).
 */
@Composable
fun SetupAlarmsStep(
    currentUser: User?,
    onUpdateUser: ((User) -> User) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var statuses by remember { mutableStateOf<List<NotificationStatus>>(emptyList()) }
    var refreshTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(refreshTick) {
        statuses = createNotificationStatuses(context)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val reminderType = currentUser?.reminderType ?: ReminderType.ALARM
    val showLockscreenDetails = currentUser?.lockscreenDetailsEnabled != false

    val infiniteTransition = rememberInfiniteTransition(label = "alarm_demo")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "alarm_pulse"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        SetupStepHeaderText(
            title = stringResource(R.string.setup_alarms_title),
            subtitle = stringResource(R.string.setup_alarms_sub)
        )

        // 1. Visual Comparison: Full-Screen Alarm vs Standard Notification
        SetupSectionLabel(text = stringResource(R.string.pref_reminder_type_title))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            VisualChoiceCard(
                title = stringResource(R.string.reminder_type_alarm),
                subtitle = stringResource(R.string.setup_alarm_fullscreen_hint),
                isSelected = reminderType == ReminderType.ALARM,
                onClick = { onUpdateUser { it.copy(reminderType = ReminderType.ALARM) } },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(92.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF0F172A)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .scale(if (reminderType == ReminderType.ALARM) pulseScale else 1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Alarm,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .width(56.dp)
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(Color.White.copy(alpha = 0.85f))
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                modifier = Modifier
                                    .width(26.dp)
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFF334155))
                            )
                            Box(
                                modifier = Modifier
                                    .width(26.dp)
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFF10B981))
                            )
                        }
                    }
                }
            }

            VisualChoiceCard(
                title = stringResource(R.string.reminder_type_notification),
                subtitle = stringResource(R.string.setup_alarm_notif_hint),
                isSelected = reminderType == ReminderType.NOTIFICATION,
                onClick = { onUpdateUser { it.copy(reminderType = ReminderType.NOTIFICATION) } },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(92.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF1E293B))
                        .padding(8.dp),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surface,
                        shadowElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Notifications,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(11.dp)
                                )
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Box(
                                    modifier = Modifier
                                        .width(52.dp)
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                                )
                                Box(
                                    modifier = Modifier
                                        .width(36.dp)
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f))
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Lock Screen Privacy Visual Comparison
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = if (LocalStrongBorders.current) 0.dp else 2.dp,
            border = dosezyStrongBorder(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.pref_lockscreen_details_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.setup_lockscreen_sub),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    AppSwitch(
                        checked = showLockscreenDetails,
                        onCheckedChange = { checked ->
                            onUpdateUser { it.copy(lockscreenDetailsEnabled = checked) }
                        }
                    )
                }

                AnimatedContent(
                    targetState = showLockscreenDetails,
                    transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(220)) },
                    label = "lockscreen_preview"
                ) { showDetails ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = dosezyStrongBorder(width = 1.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (showDetails) Icons.Default.Medication else Icons.Default.Security,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Column {
                                Text(
                                    text = stringResource(
                                        if (showDetails) R.string.setup_lockscreen_visible_title
                                        else R.string.setup_lockscreen_masked_title
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(
                                        if (showDetails) R.string.setup_lockscreen_visible_body
                                        else R.string.setup_lockscreen_masked_body
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Alarm Reliability & Permissions Checklist
        SetupSectionLabel(text = stringResource(R.string.setup_alarm_readiness_title))
        Text(
            text = stringResource(R.string.setup_alarm_readiness_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Show ALL OS alarm reliability checks ordered with Needs Fixing first (#162)
        val orderedStatuses = remember(statuses) {
            val needsFixing = statuses.filter { !it.isPassed || it.isWarning }
            val allGood = statuses.filter { it.isPassed && !it.isWarning }
            needsFixing + allGood
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            orderedStatuses.forEach { status ->
                NotificationStatusItem(
                    status = status,
                    onClick = { status.onFixClick?.invoke() }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

/**
 * Step 5: Side-by-side live visual comparisons for Theme, High-Contrast Borders, and Home Layout (#162).
 */
@Composable
fun SetupAppearanceStep(
    currentUser: User?,
    onUpdateUser: ((User) -> User) -> Unit
) {
    val activeTheme = currentUser?.theme ?: Theme.SYSTEM
    val useStrongBorders = currentUser?.thickerCalendarDayHighlight == true
    val useTimeline = currentUser?.timelineModeEnabled == true

    val infiniteTransition = rememberInfiniteTransition(label = "timeline_demo")
    val railHighlight by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "timeline_rail"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        SetupStepHeaderText(
            title = stringResource(R.string.setup_appearance_title),
            subtitle = stringResource(R.string.setup_appearance_sub)
        )

        // 1. Theme Comparison (System / Light / Dark)
        SetupSectionLabel(text = stringResource(R.string.pref_theme))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ThemePreviewCard(
                label = stringResource(R.string.theme_system),
                isSelected = activeTheme == Theme.SYSTEM,
                mode = Theme.SYSTEM,
                onClick = { onUpdateUser { it.copy(theme = Theme.SYSTEM) } },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
            ThemePreviewCard(
                label = stringResource(R.string.theme_light),
                isSelected = activeTheme == Theme.LIGHT,
                mode = Theme.LIGHT,
                onClick = { onUpdateUser { it.copy(theme = Theme.LIGHT) } },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
            ThemePreviewCard(
                label = stringResource(R.string.theme_dark),
                isSelected = activeTheme == Theme.DARK,
                mode = Theme.DARK,
                onClick = { onUpdateUser { it.copy(theme = Theme.DARK) } },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
        }

        // 2. UI Borders Visual Comparison (Soft Shadow vs High-Contrast Strong Borders)
        SetupSectionLabel(text = stringResource(R.string.setup_borders_title))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            VisualChoiceCard(
                title = stringResource(R.string.setup_borders_soft),
                subtitle = stringResource(R.string.setup_borders_soft_desc),
                isSelected = !useStrongBorders,
                onClick = { onUpdateUser { it.copy(thickerCalendarDayHighlight = false) } },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                ) {
                    MiniDoseCardGraphic(hasBorder = false)
                }
            }

            VisualChoiceCard(
                title = stringResource(R.string.setup_borders_strong),
                subtitle = stringResource(R.string.setup_borders_strong_desc),
                isSelected = useStrongBorders,
                onClick = { onUpdateUser { it.copy(thickerCalendarDayHighlight = true) } },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 0.dp,
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                ) {
                    MiniDoseCardGraphic(hasBorder = true)
                }
            }
        }

        // 3. Home View Layout Comparison (Grouped Slots vs Vertical Timeline)
        SetupSectionLabel(text = stringResource(R.string.pref_timeline_mode_title))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            VisualChoiceCard(
                title = stringResource(R.string.setup_layout_slots),
                subtitle = stringResource(R.string.setup_layout_slots_desc),
                isSelected = !useTimeline,
                onClick = { onUpdateUser { it.copy(timelineModeEnabled = false) } },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .width(42.dp)
                                .height(10.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))
                        )
                        MiniBarCard(widthFraction = 1f)
                        MiniBarCard(widthFraction = 1f)
                    }
                }
            }

            VisualChoiceCard(
                title = stringResource(R.string.setup_layout_timeline),
                subtitle = stringResource(R.string.setup_layout_timeline_desc),
                isSelected = useTimeline,
                onClick = { onUpdateUser { it.copy(timelineModeEnabled = true) } },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            val activeDot = if (railHighlight < 0.5f) 0 else 1
                            repeat(2) { idx ->
                                val dotColor by animateColorAsState(
                                    targetValue = if (idx == activeDot) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    label = "rail_dot"
                                )
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(dotColor)
                                )
                                if (idx == 0) {
                                    Box(
                                        modifier = Modifier
                                            .width(2.dp)
                                            .height(10.dp)
                                            .background(MaterialTheme.colorScheme.outlineVariant)
                                    )
                                }
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MiniBarCard(widthFraction = 1f)
                            MiniBarCard(widthFraction = 0.85f)
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

/**
 * Step 6: High-impact dose tracking habits (Slide vs Tap, Custom Intake Time, ADHD Safeguard)
 * with animated demos and a clear pointer to Menu > Preferences for fine-grained tuning (#162).
 */
@Composable
fun SetupHabitsStep(
    currentUser: User?,
    onUpdateUser: ((User) -> User) -> Unit
) {
    val useSlide = currentUser?.slideActionsEnabled != false
    val allowCustomTime = currentUser?.allowCustomDoseTime == true
    val safeguardEnabled = currentUser?.intakeSafeguardEnabled == true

    val infiniteTransition = rememberInfiniteTransition(label = "habits_demo")
    val slideProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "slide_thumb"
    )
    val ringSweep by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 35f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "safeguard_sweep"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        SetupStepHeaderText(
            title = stringResource(R.string.setup_habits_title),
            subtitle = stringResource(R.string.setup_habits_sub)
        )

        // 1. Slide to Take vs 1-Tap Button
        SetupSectionLabel(text = stringResource(R.string.pref_slide_actions_title))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            VisualChoiceCard(
                title = stringResource(R.string.setup_gesture_slide),
                subtitle = stringResource(R.string.setup_gesture_slide_desc),
                isSelected = useSlide,
                onClick = { onUpdateUser { it.copy(slideActionsEnabled = true) } },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(6.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF10B981).copy(alpha = 0.14f))
                            .padding(horizontal = 5.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        val offsetX = ((if (useSlide) slideProgress else 0.2f) * 60f).dp
                        Box(
                            modifier = Modifier
                                .offset(x = offsetX)
                                .size(26.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(Color(0xFF10B981)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Swipe,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }

            VisualChoiceCard(
                title = stringResource(R.string.setup_gesture_tap),
                subtitle = stringResource(R.string.setup_gesture_tap_desc),
                isSelected = !useSlide,
                onClick = { onUpdateUser { it.copy(slideActionsEnabled = false) } },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(34.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.TouchApp,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.home_action_take),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Manual Dose Time Recording Comparison
        SetupSectionLabel(text = stringResource(R.string.pref_manually_record_dose_time_title))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            VisualChoiceCard(
                title = stringResource(R.string.setup_time_instant),
                subtitle = stringResource(R.string.setup_time_instant_desc),
                isSelected = !allowCustomTime,
                onClick = { onUpdateUser { it.copy(allowCustomDoseTime = false) } },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = Color(0xFF10B981),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.setup_time_badge_now),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            VisualChoiceCard(
                title = stringResource(R.string.setup_time_custom),
                subtitle = stringResource(R.string.setup_time_custom_desc),
                isSelected = allowCustomTime,
                onClick = { onUpdateUser { it.copy(allowCustomDoseTime = true) } },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.AccessTime,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "08:15",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // 3. ADHD Intake Safeguard Toggle with Animated Countdown Ring
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = if (LocalStrongBorders.current) 0.dp else 2.dp,
            border = dosezyStrongBorder(),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onUpdateUser { it.copy(intakeSafeguardEnabled = !safeguardEnabled) } }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val primaryColor = MaterialTheme.colorScheme.primary
                val trackColor = MaterialTheme.colorScheme.surfaceVariant
                Box(
                    modifier = Modifier.size(44.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val stroke = 3.5.dp.toPx()
                        drawArc(
                            color = trackColor,
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                        drawArc(
                            color = primaryColor,
                            startAngle = -90f,
                            sweepAngle = if (safeguardEnabled) ringSweep else 260f,
                            useCenter = false,
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.VerifiedUser,
                        contentDescription = null,
                        tint = primaryColor,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.pref_intake_safeguard_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.setup_safeguard_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                AppSwitch(
                    checked = safeguardEnabled,
                    onCheckedChange = { checked ->
                        onUpdateUser { it.copy(intakeSafeguardEnabled = checked) }
                    }
                )
            }
        }

        // Footer Note: Point user to Preferences for remaining granular settings (#162)
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
            border = dosezyStrongBorder(color = MaterialTheme.colorScheme.primary, width = 1.dp, alpha = 0.35f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.setup_more_in_prefs_title),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.setup_more_in_prefs_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun SetupStepHeaderText(
    title: String,
    subtitle: String
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun SetupSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun VisualChoiceCard(
    title: String,
    subtitle: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    previewContent: @Composable () -> Unit
) {
    val strongBorders = LocalStrongBorders.current
    // Guard: Dual border mode styling: bright primary fill with border=null in non-border mode; primary outline in strong-border mode (#162, Rule 13)
    val bgColor by animateColorAsState(
        targetValue = when {
            isSelected && !strongBorders -> MaterialTheme.colorScheme.primary
            isSelected && strongBorders -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
            else -> MaterialTheme.colorScheme.surface
        },
        label = "choice_bg"
    )
    val borderStroke = if (strongBorders) {
        if (isSelected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        else dosezyStrongBorder(width = 1.dp)
    } else {
        null
    }
    val titleColor = when {
        isSelected && !strongBorders -> MaterialTheme.colorScheme.onPrimary
        isSelected && strongBorders -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    val subtitleColor = if (isSelected && !strongBorders) {
        MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = bgColor,
        tonalElevation = 0.dp,
        shadowElevation = if (!strongBorders && !isSelected) 2.dp else 0.dp,
        border = borderStroke,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            previewContent()
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = titleColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ThemePreviewCard(
    label: String,
    isSelected: Boolean,
    mode: Theme,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strongBorders = LocalStrongBorders.current
    // Guard: Dual border mode styling: bright primary fill with border=null in non-border mode; primary outline in strong-border mode (#162, Rule 13)
    val bgColor = when {
        isSelected && !strongBorders -> MaterialTheme.colorScheme.primary
        isSelected && strongBorders -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
        else -> MaterialTheme.colorScheme.surface
    }
    val labelColor = when {
        isSelected && !strongBorders -> MaterialTheme.colorScheme.onPrimary
        isSelected && strongBorders -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        tonalElevation = 0.dp,
        shadowElevation = if (!strongBorders && !isSelected) 2.dp else 0.dp,
        border = if (strongBorders) {
            if (isSelected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
            else dosezyStrongBorder(width = 1.dp)
        } else {
            null
        },
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(10.dp))
            ) {
                when (mode) {
                    Theme.LIGHT -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xFFF8FAFC))
                                .padding(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(14.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFF0284C7))
                            )
                        }
                    }
                    Theme.DARK -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xFF0F172A))
                                .padding(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(14.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFF38BDF8))
                            )
                        }
                    }
                    Theme.SYSTEM -> {
                        Row(modifier = Modifier.fillMaxSize()) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                                    .background(Color(0xFFF8FAFC))
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                                    .background(Color(0xFF0F172A))
                            )
                        }
                    }
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                color = labelColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MiniDoseCardGraphic(hasBorder: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = if (hasBorder) 0.22f else 0.14f))
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(
                modifier = Modifier
                    .width(56.dp)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f))
            )
            Box(
                modifier = Modifier
                    .width(36.dp)
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f))
            )
        }
    }
}

@Composable
private fun MiniBarCard(widthFraction: Float) {
    Box(
        modifier = Modifier
            .fillMaxWidth(widthFraction)
            .height(16.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f))
    )
}
