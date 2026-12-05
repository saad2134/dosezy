package com.example.dosezy.ui.components

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.example.dosezy.ui.theme.dosezyFieldUnfocusedBorderColor
import com.example.dosezy.ui.theme.dosezyStrongBorder
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.R
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.utils.TimeFormatUtils
import java.time.LocalDateTime
import java.time.LocalTime

enum class DoseTimeSelectionMode {
    JUST_NOW,
    SCHEDULED_TIME,
    CUSTOM_TIME
}

@RequiresApi(Build.VERSION_CODES.O)
@Composable
fun RecordDoseTimeDialog(
    entry: ScheduleEntry,
    medicineName: String,
    timeFormat: TimeFormat = TimeFormat.SYSTEM,
    allowDoseNotes: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (LocalDateTime, String?) -> Unit
) {
    val now = remember { LocalDateTime.now() }
    val scheduledTime = entry.scheduledDateTime
    // Guard: Past entries default to scheduled time rather than current time to prevent accidental distortion of historical records (#109)
    val isPastEntry = remember { scheduledTime.toLocalDate().isBefore(java.time.LocalDate.now()) }

    var selectedMode by remember {
        mutableStateOf(
            if (isPastEntry) DoseTimeSelectionMode.SCHEDULED_TIME else DoseTimeSelectionMode.JUST_NOW
        )
    }
    var doseNote by remember { mutableStateOf("") }

    var customTime by remember {
        mutableStateOf(
            if (scheduledTime.isBefore(now)) scheduledTime.toLocalTime() else now.toLocalTime()
        )
    }

    var showGridTimePicker by remember { mutableStateOf(false) }

    fun showTimePicker() {
        showGridTimePicker = true
    }

    val context = androidx.compose.ui.platform.LocalContext.current
    val resolvedTimeFormat = TimeFormatUtils.resolve(timeFormat, context)
    val activeLocale = androidx.core.os.ConfigurationCompat.getLocales(
        androidx.compose.ui.platform.LocalConfiguration.current
    )[0] ?: java.util.Locale.getDefault()
    val formattedNow = TimeFormatUtils.formatTime(now, resolvedTimeFormat, activeLocale, context)
    val formattedScheduled = TimeFormatUtils.formatTime(scheduledTime, resolvedTimeFormat, activeLocale, context)
    val formattedCustom = TimeFormatUtils.formatLocalTime(customTime, resolvedTimeFormat, activeLocale, context)

    AlertDialog(
        onDismissRequest = onDismiss,
        tonalElevation = 0.dp,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(24.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                // Header icon (Squircle frame)
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.AccessTime,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = stringResource(R.string.record_dose_time_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.record_dose_time_subtitle, medicineName),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Option 1: Just Now (only valid for current/today's doses)
                if (!isPastEntry) {
                    DoseTimeOptionCard(
                        title = stringResource(R.string.record_dose_time_just_now, formattedNow),
                        isSelected = selectedMode == DoseTimeSelectionMode.JUST_NOW,
                        onClick = { selectedMode = DoseTimeSelectionMode.JUST_NOW }
                    )
                }

                // Option 2: Scheduled Time
                DoseTimeOptionCard(
                    title = stringResource(R.string.record_dose_time_scheduled, formattedScheduled),
                    isSelected = selectedMode == DoseTimeSelectionMode.SCHEDULED_TIME,
                    onClick = { selectedMode = DoseTimeSelectionMode.SCHEDULED_TIME }
                )

                // Option 3: Custom Time
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (selectedMode == DoseTimeSelectionMode.CUSTOM_TIME) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                    },
                    border = if (selectedMode == DoseTimeSelectionMode.CUSTOM_TIME) {
                        androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                    } else {
                        dosezyStrongBorder(width = 1.dp)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { selectedMode = DoseTimeSelectionMode.CUSTOM_TIME }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            RadioButton(
                                selected = selectedMode == DoseTimeSelectionMode.CUSTOM_TIME,
                                onClick = { selectedMode = DoseTimeSelectionMode.CUSTOM_TIME }
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.record_dose_time_custom, formattedCustom),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (selectedMode == DoseTimeSelectionMode.CUSTOM_TIME) FontWeight.SemiBold else FontWeight.Normal,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        TextButton(
                            onClick = { showTimePicker() },
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.primary
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.record_dose_time_select),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (allowDoseNotes) {
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = doseNote,
                        onValueChange = { if (it.length <= 250) doseNote = it },
                        placeholder = {
                            Text(
                                text = stringResource(R.string.dialog_dose_note_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        minLines = 2,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = dosezyFieldUnfocusedBorderColor()
                        )
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val resolvedDateTime = when (selectedMode) {
                        DoseTimeSelectionMode.JUST_NOW -> LocalDateTime.now()
                        DoseTimeSelectionMode.SCHEDULED_TIME -> entry.scheduledDateTime
                        DoseTimeSelectionMode.CUSTOM_TIME -> {
                            // Guard: Resolve post-midnight late intake cleanly onto today's date rather than backdating ~24h (#BUG-CUSTOM-MIDNIGHT)
                            com.example.dosezy.utils.FormStateSavers.resolveCustomDoseDateTime(
                                scheduledDateTime = entry.scheduledDateTime,
                                customTime = customTime,
                                now = now
                            )
                        }
                    }
                    onConfirm(resolvedDateTime, doseNote.trim().takeIf { it.isNotBlank() })
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Text(
                    text = stringResource(R.string.record_dose_time_confirm),
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(stringResource(R.string.cancel))
            }
        }
    )

    if (showGridTimePicker) {
        GridTimePickerDialog(
            initialTime = customTime,
            timeFormat = timeFormat,
            onTimeSelected = { newTime ->
                customTime = newTime
                selectedMode = DoseTimeSelectionMode.CUSTOM_TIME
                showGridTimePicker = false
            },
            onDismiss = { showGridTimePicker = false }
        )
    }
}

@Composable
private fun DoseTimeOptionCard(
    title: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
        },
        border = if (isSelected) {
            androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            dosezyStrongBorder(width = 1.dp)
        },
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = isSelected,
                onClick = onClick
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
