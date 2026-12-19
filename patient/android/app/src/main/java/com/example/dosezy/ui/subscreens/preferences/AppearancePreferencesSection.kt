/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.subscreens.preferences

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BorderStyle
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.filled.ViewTimeline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.example.dosezy.ui.components.AppSwitch
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.R
import com.example.dosezy.data.model.NotificationIconStyle
import com.example.dosezy.data.model.Theme
import com.example.dosezy.data.model.User
import com.example.dosezy.ui.components.PreferenceItem
import com.example.dosezy.ui.theme.dosezyStrongBorder

fun LazyListScope.appearancePreferencesSection(
    currentUser: User?,
    onThemeClick: () -> Unit,
    onNotificationIconClick: () -> Unit = {},
    onTimelineModeChange: (Boolean) -> Unit,
    onThickerCalendarChange: (Boolean) -> Unit,
    onHideAddNavButtonChange: (Boolean) -> Unit,
    onSlotRollupChange: (Boolean) -> Unit = {},
    searchQuery: String = "",
    showHeader: Boolean = true
) {
    val query = searchQuery.trim()

    item {
        val themeTitle = stringResource(R.string.pref_theme)
        val themeVal = when (currentUser?.theme ?: Theme.SYSTEM) {
            Theme.SYSTEM -> stringResource(R.string.theme_system)
            Theme.LIGHT -> stringResource(R.string.theme_light)
            Theme.DARK -> stringResource(R.string.theme_dark)
        }
        val notifIconTitle = stringResource(R.string.pref_notification_icon_style_title)
        val notifIconVal = when (currentUser?.notificationIconStyle ?: NotificationIconStyle.DEFAULT) {
            NotificationIconStyle.DEFAULT -> stringResource(R.string.notif_icon_style_default)
            NotificationIconStyle.MONOCHROME_WHITE -> stringResource(R.string.notif_icon_style_white)
            NotificationIconStyle.MONOCHROME_BLACK -> stringResource(R.string.notif_icon_style_black)
        }
        val timelineTitle = stringResource(R.string.pref_timeline_mode_title)
        val timelineDesc = stringResource(R.string.pref_timeline_mode_desc)
        val calendarTitle = stringResource(R.string.pref_calendar_thicker_highlight_title)
        val calendarDesc = stringResource(R.string.pref_calendar_thicker_highlight_desc)
        val hideAddTitle = stringResource(R.string.pref_hide_add_nav_button_title)
        val hideAddDesc = stringResource(R.string.pref_hide_add_nav_button_desc)
        val rollupTitle = stringResource(R.string.pref_slot_rollup_title)
        val rollupDesc = stringResource(R.string.pref_slot_rollup_desc)

        val matchesTheme = query.isEmpty() || themeTitle.contains(query, ignoreCase = true) || themeVal.contains(query, ignoreCase = true)
        val matchesNotifIcon = query.isEmpty() || notifIconTitle.contains(query, ignoreCase = true) || notifIconVal.contains(query, ignoreCase = true)
        val matchesTimeline = query.isEmpty() || timelineTitle.contains(query, ignoreCase = true) || timelineDesc.contains(query, ignoreCase = true)
        val matchesCalendar = query.isEmpty() || calendarTitle.contains(query, ignoreCase = true) || calendarDesc.contains(query, ignoreCase = true)
        val matchesHideAdd = query.isEmpty() || hideAddTitle.contains(query, ignoreCase = true) || hideAddDesc.contains(query, ignoreCase = true)
        val matchesRollup = query.isEmpty() || rollupTitle.contains(query, ignoreCase = true) || rollupDesc.contains(query, ignoreCase = true)

        val hasAnyMatch = matchesTheme || matchesNotifIcon || matchesTimeline || matchesCalendar || matchesHideAdd || matchesRollup

        if (hasAnyMatch) {
            Column {
                if (showHeader) {
                    Text(
                        text = stringResource(R.string.pref_section_appearance),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp)
                    )
                }

                if (matchesTheme) {
                    PreferenceItem(
                        title = themeTitle,
                        currentValue = themeVal,
                        iconName = "palette",
                        onClick = onThemeClick
                    )
                }

                if (matchesNotifIcon) {
                    PreferenceItem(
                        title = notifIconTitle,
                        currentValue = notifIconVal,
                        iconName = "notification_icon",
                        onClick = onNotificationIconClick
                    )
                }

                if (matchesTimeline) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                        shadowElevation = 2.dp,
                        border = dosezyStrongBorder(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f).padding(end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ViewTimeline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                                Column {
                                    Text(
                                        text = timelineTitle,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = timelineDesc,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            AppSwitch(
                                checked = currentUser?.timelineModeEnabled == true,
                                onCheckedChange = onTimelineModeChange
                            )
                        }
                    }
                }

                if (matchesCalendar) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                        shadowElevation = 2.dp,
                        border = dosezyStrongBorder(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f).padding(end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.BorderStyle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                                Column {
                                    Text(
                                        text = calendarTitle,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = calendarDesc,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            AppSwitch(
                                checked = currentUser?.thickerCalendarDayHighlight == true,
                                onCheckedChange = onThickerCalendarChange
                            )
                        }
                    }
                }

                if (matchesHideAdd) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                        shadowElevation = 2.dp,
                        border = dosezyStrongBorder(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f).padding(end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                                Column {
                                    Text(
                                        text = hideAddTitle,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = hideAddDesc,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            AppSwitch(
                                checked = currentUser?.hideAddMedicineNavButton == true,
                                onCheckedChange = onHideAddNavButtonChange
                            )
                        }
                    }
                }

                if (matchesRollup) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                        shadowElevation = 2.dp,
                        border = dosezyStrongBorder(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f).padding(end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.UnfoldMore,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                                Column {
                                    Text(
                                        text = rollupTitle,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = rollupDesc,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            AppSwitch(
                                checked = currentUser?.slotRollupEnabled == true,
                                onCheckedChange = onSlotRollupChange
                            )
                        }
                    }
                }
            }
        }
    }
}
