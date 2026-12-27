/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.subscreens.preferences

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.example.dosezy.ui.theme.dosezyStrongBorder
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.R
import com.example.dosezy.data.model.User

/**
 * Categorical preference sections for the 2-column squircle grid hub (#154).
 */
enum class PreferenceSection(
    @StringRes val titleRes: Int,
    @StringRes val descRes: Int,
    val icon: ImageVector,
    val settingsCount: Int
) {
    GENERAL(
        titleRes = R.string.pref_section_general,
        descRes = R.string.pref_section_general_desc,
        icon = Icons.Default.Language,
        settingsCount = 3
    ),
    APPEARANCE(
        titleRes = R.string.pref_section_appearance,
        descRes = R.string.pref_section_appearance_desc,
        icon = Icons.Default.Palette,
        settingsCount = 6
    ),
    NOTIFICATIONS(
        titleRes = R.string.pref_section_notifications,
        descRes = R.string.pref_section_notifications_desc,
        icon = Icons.Default.NotificationsActive,
        settingsCount = 10
    ),
    DOSE_TRACKING(
        titleRes = R.string.pref_section_dose_tracking,
        descRes = R.string.pref_section_dose_tracking_desc,
        icon = Icons.Default.Schedule,
        settingsCount = 10
    )
}

/**
 * Restores factory default preference values on this [User] for either a single
 * [PreferenceSection] or all sections when [section] is null (#170).
 * Profile identity, active status, and medical history fields are preserved.
 */
fun User.withResetPreferences(section: PreferenceSection? = null): User {
    if (section == null) {
        return PreferenceSection.entries.fold(this) { acc, sec ->
            acc.withResetPreferences(sec)
        }
    }
    val defaults = User(
        fullName = fullName,
        age = age,
        gender = gender,
        contactNumber = contactNumber
    )
    return when (section) {
        PreferenceSection.GENERAL -> copy(
            language = defaults.language,
            timeFormat = defaults.timeFormat,
            weekendDays = defaults.weekendDays
        )
        PreferenceSection.APPEARANCE -> copy(
            theme = defaults.theme,
            notificationIconStyle = defaults.notificationIconStyle,
            timelineModeEnabled = defaults.timelineModeEnabled,
            thickerCalendarDayHighlight = defaults.thickerCalendarDayHighlight,
            hideAddMedicineNavButton = defaults.hideAddMedicineNavButton,
            slotRollupEnabled = defaults.slotRollupEnabled
        )
        PreferenceSection.NOTIFICATIONS -> copy(
            reminderType = defaults.reminderType,
            slideActionsEnabled = defaults.slideActionsEnabled,
            lockscreenDetailsEnabled = defaults.lockscreenDetailsEnabled,
            alarmSound = defaults.alarmSound,
            customAlarmSoundPath = defaults.customAlarmSoundPath,
            customAlarmSoundTitle = defaults.customAlarmSoundTitle,
            alarmDurationSeconds = defaults.alarmDurationSeconds,
            snoozeDuration = defaults.snoozeDuration,
            customSnoozePopupEnabled = defaults.customSnoozePopupEnabled,
            naggingRemindersEnabled = defaults.naggingRemindersEnabled,
            naggingIntervalMinutes = defaults.naggingIntervalMinutes,
            naggingMaxRepeats = defaults.naggingMaxRepeats
        )
        PreferenceSection.DOSE_TRACKING -> copy(
            allowDoseSkipping = defaults.allowDoseSkipping,
            allowCustomDoseTime = defaults.allowCustomDoseTime,
            allowDoseAdjustment = defaults.allowDoseAdjustment,
            allowDoseUndo = defaults.allowDoseUndo,
            allowDoseNotes = defaults.allowDoseNotes,
            promptDoseNotes = defaults.promptDoseNotes,
            intakeSafeguardEnabled = defaults.intakeSafeguardEnabled,
            intakeCountdownSeconds = defaults.intakeCountdownSeconds,
            considerLateAfter = defaults.considerLateAfter,
            considerMissedAfter = defaults.considerMissedAfter
        )
    }
}

/**
 * Returns true when at least one setting in [section] (or any section when null)
 * differs from its default value on this [User] (#170).
 */
fun User.hasModifiedPreferences(section: PreferenceSection? = null): Boolean =
    this != withResetPreferences(section)

/**
 * Shared squircle card button to reset either all preferences ([section] == null)
 * or a single preference category back to defaults (#170, Rule 12).
 */
@Composable
fun ResetPreferencesCard(
    section: PreferenceSection?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val containerColor = if (enabled) {
        MaterialTheme.colorScheme.surface
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    }
    // Guard: Omit border in non-border mode (LocalStrongBorders == false) and show outline only in Strong Borders mode
    val border = dosezyStrongBorder(
        color = if (enabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
        alpha = if (enabled) 0.65f else 0.45f
    )
    val titleText = if (section == null) {
        stringResource(R.string.pref_reset_all)
    } else {
        stringResource(R.string.pref_reset_category, stringResource(section.titleRes))
    }
    val descText = when {
        !enabled -> stringResource(R.string.pref_reset_already_default)
        section == null -> stringResource(R.string.pref_reset_all_desc)
        else -> stringResource(R.string.pref_reset_category_desc)
    }

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(16.dp), // Guard: Strict squircle geometry (Rule 12)
        color = containerColor,
        tonalElevation = 0.dp,
        shadowElevation = if (enabled) 2.dp else 0.dp,
        border = border
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (enabled) {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = null,
                        tint = if (enabled) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                        },
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f, fill = false)) {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (enabled) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    }
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = descText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                        alpha = if (enabled) 0.9f else 0.65f
                    )
                )
            }
        }
    }
}

/**
 * Appends the per-category reset button and bottom navigation bar inset spacer
 * to a preference category [LazyColumn] (#170).
 */
fun LazyListScope.preferenceSectionResetFooter(
    section: PreferenceSection,
    enabled: Boolean,
    onClick: () -> Unit
) {
    item {
        Spacer(modifier = Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            ResetPreferencesCard(
                section = section,
                enabled = enabled,
                onClick = onClick
            )
        }
        Spacer(modifier = Modifier.windowInsetsBottomHeight(androidx.compose.foundation.layout.WindowInsets.navigationBars))
        Spacer(modifier = Modifier.height(32.dp))
    }
}

/**
 * Square squircle button card representing a preference section (#154, Rule 12).
 */
@Composable
fun PreferenceSectionCard(
    section: PreferenceSection,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .defaultMinSize(minHeight = 170.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp), // Guard: Strict squircle geometry (Rule 12)
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 4.dp,
        border = dosezyStrongBorder()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Guard: High-visibility 48dp squircle icon pedestal for enhanced elderly accessibility (Rule 12)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = section.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Guard: Dynamic layout prevents content cutoff across all screen widths and accessibility text scales
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(section.titleRes),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.5.sp,
                        lineHeight = 20.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = stringResource(section.descRes),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(5.dp))
                val countText = if (section.settingsCount == 1) {
                    stringResource(R.string.pref_setting_count_single)
                } else {
                    stringResource(R.string.pref_settings_count, section.settingsCount)
                }
                Text(
                    text = countText,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp
                    ),
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
