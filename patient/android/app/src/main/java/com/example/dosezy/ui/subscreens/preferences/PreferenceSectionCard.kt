/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.subscreens.preferences

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.example.dosezy.ui.theme.dosezyStrongBorder
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.R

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
        settingsCount = 1
    ),
    APPEARANCE(
        titleRes = R.string.pref_section_appearance,
        descRes = R.string.pref_section_appearance_desc,
        icon = Icons.Default.Palette,
        settingsCount = 5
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
