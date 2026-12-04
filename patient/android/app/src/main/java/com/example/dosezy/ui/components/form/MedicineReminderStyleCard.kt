/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.components.form

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.dosezy.R
import com.example.dosezy.data.model.ReminderType
import com.example.dosezy.ui.theme.dosezyStrongBorder

/**
 * Card: Reminder Style Card (Alarm vs Notification) (#111)
 * Allows choosing whether this specific medication uses Alarm, Notification, or Profile Default.
 */
@Composable
fun MedicineReminderStyleCard(
    selectedReminderType: ReminderType?,
    onReminderTypeChange: (ReminderType?) -> Unit,
    profileDefaultType: ReminderType = ReminderType.ALARM,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = dosezyStrongBorder()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.NotificationsActive,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = stringResource(R.string.form_reminder_type),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                ) {
                    Text(
                        text = stringResource(R.string.optional),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = stringResource(R.string.form_reminder_type_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Profile Default on top row, Alarm and Notification split into 2 side-by-side columns below
            val defaultOption = Triple(
                null as ReminderType?,
                stringResource(
                    R.string.reminder_type_default,
                    if (profileDefaultType == ReminderType.ALARM) {
                        stringResource(R.string.reminder_type_alarm)
                    } else {
                        stringResource(R.string.reminder_type_notification)
                    }
                ),
                Icons.Default.Tune
            )
            val splitOptions = listOf(
                Triple(
                    ReminderType.ALARM as ReminderType?,
                    stringResource(R.string.reminder_type_alarm),
                    Icons.Default.Alarm
                ),
                Triple(
                    ReminderType.NOTIFICATION as ReminderType?,
                    stringResource(R.string.reminder_type_notification),
                    Icons.Default.Notifications
                )
            )

            @Composable
            fun ReminderStyleOptionCard(
                type: ReminderType?,
                label: String,
                icon: androidx.compose.ui.graphics.vector.ImageVector,
                modifier: Modifier = Modifier
            ) {
                val isSelected = selectedReminderType == type
                // Guard: Invert selected/unselected style to match Border OFF primary fill & Border ON strong stroke parity across form cards
                val containerColor = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surface
                }
                val contentColor = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                val borderStroke = if (isSelected) {
                    null
                } else {
                    dosezyStrongBorder(width = 1.dp)
                }

                Surface(
                    modifier = modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onReminderTypeChange(type) },
                    shape = RoundedCornerShape(12.dp),
                    color = containerColor,
                    border = borderStroke
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = contentColor
                            )
                            val subtitle = when (type) {
                                ReminderType.ALARM -> stringResource(R.string.reminder_type_alarm_desc)
                                ReminderType.NOTIFICATION -> stringResource(R.string.reminder_type_notification_desc)
                                null -> null
                            }
                            if (subtitle != null) {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = contentColor.copy(alpha = 0.8f)
                                )
                            }
                        }
                    }
                }
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                ReminderStyleOptionCard(
                    type = defaultOption.first,
                    label = defaultOption.second,
                    icon = defaultOption.third,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    splitOptions.forEach { (type, label, icon) ->
                        ReminderStyleOptionCard(
                            type = type,
                            label = label,
                            icon = icon,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }
                }
            }
        }
    }
}
