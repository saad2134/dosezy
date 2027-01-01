/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.subscreens

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlarmOff
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.example.dosezy.ui.theme.dosezyStrongBorder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.example.dosezy.R
import com.example.dosezy.data.model.Language
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.getLocalizedDosageDisplay
import com.example.dosezy.data.model.getLocalizedFrequencyDisplay
import com.example.dosezy.domain.ConsumptionDurationSpan
import com.example.dosezy.domain.MedicineConsumptionSummary
import com.example.dosezy.domain.MedicineDoseHistoryItem
import com.example.dosezy.ui.components.TopBar
import com.example.dosezy.ui.components.mirrorInRtl
import com.example.dosezy.ui.components.navigateSafely
import com.example.dosezy.ui.screens.MedicineImage
import com.example.dosezy.ui.theme.dosezyStrongBorder
import com.example.dosezy.ui.viewmodels.AnalyticsViewModel
import com.example.dosezy.utils.DosageFormatUtils
import com.example.dosezy.utils.LocaleHelper
import com.example.dosezy.utils.TimeFormatUtils
import com.example.dosezy.utils.sharedAnalyticsViewModel
import java.util.Locale

enum class MedicineHistoryScopeFilter {
    ALL, ACTIVE, DISCONTINUED
}

enum class DoseHistoryStatusFilter {
    ALL, TAKEN, MISSED, SKIPPED
}

/**
 * Formats a [ConsumptionDurationSpan] into a concise localized duration string (#171).
 */
@Composable
fun formatConsumptionDurationText(span: ConsumptionDurationSpan): String {
    if (span.totalDays == 0L) {
        return stringResource(R.string.history_duration_today)
    }
    val yearsText = when (span.years) {
        0 -> null
        1 -> stringResource(R.string.history_year_single)
        else -> stringResource(R.string.history_years_plural, span.years)
    }
    val monthsText = when (span.months) {
        0 -> null
        1 -> stringResource(R.string.history_month_single)
        else -> stringResource(R.string.history_months_plural, span.months)
    }
    val daysText = when (span.days) {
        0 -> null
        1 -> stringResource(R.string.history_day_single)
        else -> stringResource(R.string.history_days_plural, span.days)
    }

    return when {
        span.years > 0 -> listOfNotNull(yearsText, monthsText).joinToString(" ")
        span.months >= 2 -> monthsText ?: ""
        span.months == 1 -> listOfNotNull(monthsText, daysText).joinToString(" ")
        else -> daysText ?: stringResource(R.string.history_days_plural, span.totalDays.toInt())
    }
}

/**
 * Formats a concise human-readable consumption headline describing how long and since when
 * a medication has been consumed (#171).
 */
@Composable
fun formatConsumptionHeadline(
    summary: MedicineConsumptionSummary,
    locale: Locale
): String {
    val sinceDate = summary.effectiveSinceDate
    val span = summary.durationSpan
    val formattedSince = sinceDate?.let { TimeFormatUtils.formatStandardDate(it, locale) }

    if (summary.medicine.isArchived) {
        return if (summary.takenCount > 0 && formattedSince != null && span != null) {
            val endDate = summary.lastTakenDate ?: summary.effectiveEndDate
            val formattedEnd = TimeFormatUtils.formatStandardDate(endDate, locale)
            if (endDate != sinceDate) {
                val durationLabel = formatConsumptionDurationText(span)
                stringResource(R.string.history_taken_for_range, durationLabel, formattedSince, formattedEnd)
            } else {
                stringResource(R.string.history_taken_on_date, formattedSince)
            }
        } else {
            stringResource(R.string.history_discontinued_none)
        }
    }

    if (summary.takenCount == 0) {
        return if (formattedSince != null) {
            stringResource(R.string.history_scheduled_since_none, formattedSince)
        } else {
            stringResource(R.string.history_no_doses_yet)
        }
    }

    if (formattedSince == null || span == null) {
        return stringResource(R.string.history_doses_logged_count, summary.takenCount)
    }

    if (span.totalDays == 0L) {
        return stringResource(R.string.history_started_today, formattedSince)
    }

    val durationLabel = formatConsumptionDurationText(span)
    return stringResource(R.string.history_taking_for_since, durationLabel, formattedSince)
}

/**
 * Summary card representing one medication's consumption duration and total intake (#171, Rule 12).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MedicineConsumptionSummaryCard(
    summary: MedicineConsumptionSummary,
    activeLocale: Locale,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val medicine = summary.medicine
    val headline = formatConsumptionHeadline(summary, activeLocale)
    // Guard: Use localized units and omit blank chip when DosageUnit.NONE produces empty string (#BUG-HISTORY-LOCALE-NONE)
    val totalQtyDisplay = if (summary.takenCount > 0) {
        DosageFormatUtils.formatLocalizedDosageDisplay(summary.totalConsumedUnits, medicine.dosageUnit)
            .takeIf { it.isNotBlank() }
    } else {
        null
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp), // Guard: Strict squircle geometry (Rule 12)
        color = if (medicine.isArchived) {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        tonalElevation = 0.dp,
        shadowElevation = if (medicine.isArchived) 0.dp else 2.dp,
        border = dosezyStrongBorder()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MedicineImage(
                imageUri = medicine.imageUri,
                pillShape = medicine.pillShape,
                pillColor = medicine.pillColor,
                modifier = Modifier
                    .size(48.dp)
                    .alpha(if (medicine.isArchived) 0.72f else 1f)
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = medicine.medicationName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    // Guard: Use 6dp radius on compact inline status badges so vertical ends stay visibly squircle rather than pill-shaped
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (medicine.isArchived) {
                            MaterialTheme.colorScheme.surfaceVariant
                        } else {
                            Color(0xFF10B981).copy(alpha = 0.14f)
                        }
                    ) {
                        Text(
                            text = stringResource(
                                if (medicine.isArchived) R.string.history_status_discontinued else R.string.history_status_active
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (medicine.isArchived) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
                                if (isDarkTheme) Color(0xFF34D399) else Color(0xFF047857)
                            },
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(3.dp))

                Text(
                    text = headline,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(6.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val dosesLabel = if (summary.takenCount == 1) {
                        stringResource(R.string.history_dose_single)
                    } else {
                        stringResource(R.string.history_doses_logged_count, summary.takenCount)
                    }
                    HistoryMetricChip(
                        text = dosesLabel,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (totalQtyDisplay != null) {
                        HistoryMetricChip(
                            text = totalQtyDisplay,
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    summary.adherenceRate?.let { rate ->
                        val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
                        val (rateBg, rateText) = when {
                            rate >= 80 -> Color(0xFF10B981).copy(alpha = 0.14f) to (if (isDarkTheme) Color(0xFF34D399) else Color(0xFF047857))
                            rate >= 50 -> Color(0xFFF59E0B).copy(alpha = 0.14f) to (if (isDarkTheme) Color(0xFFFBBF24) else Color(0xFF9A3412))
                            else -> Color(0xFFEF4444).copy(alpha = 0.14f) to (if (isDarkTheme) Color(0xFFF87171) else Color(0xFFB91C1C))
                        }
                        HistoryMetricChip(
                            text = "$rate%",
                            containerColor = rateBg,
                            contentColor = rateText
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = stringResource(R.string.history_view_details_cd),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp).mirrorInRtl()
                )
            }
        }
    }
}

@Composable
private fun HistoryMetricChip(
    text: String,
    containerColor: Color,
    contentColor: Color
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = containerColor
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

/**
 * Full consumption history and dose log screen for a single [medicineId] (#171).
 */
@RequiresApi(Build.VERSION_CODES.O)
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MedicineHistoryScreen(
    navController: NavController,
    medicineId: String,
    analyticsViewModel: AnalyticsViewModel = sharedAnalyticsViewModel()
) {
    val uiState by analyticsViewModel.uiState.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        analyticsViewModel.refresh()
    }

    val currentUser = uiState.currentUser
    val summary = remember(uiState.medicineHistories, medicineId) {
        uiState.medicineHistories.find { it.medicine.medicineId == medicineId }
    }
    val currentLang = currentUser?.language ?: LocaleHelper.getSavedLanguage(context)
    val activeLocale = remember(currentLang, context) { LocaleHelper.getLocale(currentLang, context) }
    val timeFormat = TimeFormatUtils.resolve(currentUser?.timeFormat, context, activeLocale)

    var selectedStatusFilter by androidx.compose.runtime.saveable.rememberSaveable(
        medicineId,
        stateSaver = com.example.dosezy.utils.FormStateSavers.enumSaver(DoseHistoryStatusFilter.ALL)
    ) { mutableStateOf(DoseHistoryStatusFilter.ALL) }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopBar(
                navController = navController,
                currentUser = currentUser,
                title = summary?.medicine?.medicationName ?: stringResource(R.string.history_screen_title),
                subtitle = if (summary != null) stringResource(R.string.history_screen_title) else null,
                showBackButton = true,
                actions = {
                    if (summary != null) {
                        Surface(
                            onClick = { navController.navigateSafely("edit_med/${summary.medicine.medicineId}") },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                            border = dosezyStrongBorder(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = stringResource(R.string.action_edit_medicine_cd),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                }
            )
        }
    ) { paddingValues ->
        if (uiState.isLoading && summary == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidth = 3.dp
                )
            }
        } else if (summary == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.history_medicine_not_found),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            val medicine = summary.medicine
            val headline = formatConsumptionHeadline(summary, activeLocale)
            val totalQtyText = DosageFormatUtils.formatLocalizedDosageDisplay(summary.totalConsumedUnits, medicine.dosageUnit)
                .ifBlank { "-" }

            val filteredEntries = remember(summary.logEntries, selectedStatusFilter) {
                when (selectedStatusFilter) {
                    DoseHistoryStatusFilter.ALL -> summary.logEntries
                    DoseHistoryStatusFilter.TAKEN -> summary.logEntries.filter {
                        it.effectiveStatus == MedicationStatus.TAKEN_ON_TIME ||
                            it.effectiveStatus == MedicationStatus.TAKEN_LATE
                    }
                    DoseHistoryStatusFilter.MISSED -> summary.logEntries.filter {
                        it.effectiveStatus == MedicationStatus.MISSED
                    }
                    DoseHistoryStatusFilter.SKIPPED -> summary.logEntries.filter {
                        it.effectiveStatus == MedicationStatus.SKIPPED
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                }

                // Header Overview & Duration Card
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp), // Guard: Strict squircle geometry (Rule 12)
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                        shadowElevation = 2.dp,
                        border = dosezyStrongBorder()
                    ) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                MedicineImage(
                                    imageUri = medicine.imageUri,
                                    pillShape = medicine.pillShape,
                                    pillColor = medicine.pillColor,
                                    modifier = Modifier.size(56.dp)
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = medicine.medicationName,
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        // Guard: Use 6dp radius on compact inline status badges so vertical ends stay visibly squircle rather than pill-shaped
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = if (medicine.isArchived) {
                                                MaterialTheme.colorScheme.surfaceVariant
                                            } else {
                                                Color(0xFF10B981).copy(alpha = 0.14f)
                                            }
                                        ) {
                                            Text(
                                                text = stringResource(
                                                    if (medicine.isArchived) R.string.history_status_discontinued else R.string.history_status_active
                                                ),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (medicine.isArchived) {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                } else {
                                                    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
                                                    if (isDarkTheme) Color(0xFF34D399) else Color(0xFF047857)
                                                },
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    val nowDt = java.time.LocalDateTime.now()
                                    // Guard: Format dosage in active locale, resolve active phase, and omit blank dosage segment for DosageUnit.NONE
                                    val overviewSubtitle = listOfNotNull(
                                        medicine.getLocalizedDosageDisplay(dateTime = nowDt).takeIf { it.isNotBlank() },
                                        medicine.getLocalizedFrequencyDisplay(nowDt.toLocalDate()).takeIf { it.isNotBlank() }
                                    ).joinToString(" • ")
                                    Text(
                                        text = overviewSubtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            // Consumption duration banner
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.History,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = headline,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        if (summary.lastTakenDate != null) {
                                            val lastTakenFormatted = TimeFormatUtils.formatStandardDate(summary.lastTakenDate, activeLocale)
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = stringResource(R.string.history_last_taken, lastTakenFormatted),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 2x2 Summary KPI Grid: IntrinsicSize.Max + fillMaxHeight equalizes sibling card heights (#21) & accessible colors (#5)
                item {
                    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
                    val greenColor = com.example.dosezy.ui.theme.DosezySemanticColors.greenText(isDarkTheme)
                    val amberColor = com.example.dosezy.ui.theme.DosezySemanticColors.amberText(isDarkTheme)
                    val redColor = com.example.dosezy.ui.theme.DosezySemanticColors.redText(isDarkTheme)
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            StatCard(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                title = stringResource(R.string.history_total_doses_taken),
                                value = "${summary.takenCount}",
                                subtitle = totalQtyText,
                                icon = Icons.Default.CheckCircle,
                                color = greenColor,
                                bgColor = greenColor.copy(alpha = 0.12f)
                            )
                            StatCard(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                title = stringResource(R.string.analytics_adherence_rate),
                                value = summary.adherenceRate?.let { "$it%" } ?: "-",
                                subtitle = if (summary.decidedScheduledCount > 0) {
                                    "${summary.takenOnTimeCount}/${summary.decidedScheduledCount}"
                                } else {
                                    stringResource(R.string.freq_as_needed)
                                },
                                icon = Icons.Default.Insights,
                                color = MaterialTheme.colorScheme.primary,
                                bgColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            StatCard(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                title = stringResource(R.string.analytics_taken_late),
                                value = "${summary.takenLateCount}",
                                subtitle = if (summary.takenCount > 0) {
                                    "${((summary.takenLateCount.toDouble() / summary.takenCount) * 100).toInt()}%"
                                } else "0%",
                                icon = Icons.Default.HourglassTop,
                                color = amberColor,
                                bgColor = amberColor.copy(alpha = 0.12f)
                            )
                            StatCard(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                title = stringResource(R.string.analytics_missed_doses),
                                value = "${summary.missedCount}",
                                subtitle = stringResource(R.string.analytics_skipped_doses) + ": ${summary.skippedCount}",
                                icon = Icons.Default.AlarmOff,
                                color = redColor,
                                bgColor = redColor.copy(alpha = 0.12f)
                            )
                        }
                    }
                }

                // Dose Log Header & Status Filter Pills
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.history_dose_timeline_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val filters = listOf(
                                DoseHistoryStatusFilter.ALL to R.string.range_all,
                                DoseHistoryStatusFilter.TAKEN to R.string.status_taken,
                                DoseHistoryStatusFilter.MISSED to R.string.status_missed,
                                DoseHistoryStatusFilter.SKIPPED to R.string.status_skipped
                            )
                            filters.forEach { (filter, labelRes) ->
                                val selected = selectedStatusFilter == filter
                                Surface(
                                    onClick = { selectedStatusFilter = filter },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                                    },
                                    border = if (selected) null else dosezyStrongBorder(),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = stringResource(labelRes),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.onPrimary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (filteredEntries.isEmpty()) {
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = dosezyStrongBorder()
                        ) {
                            Text(
                                text = stringResource(R.string.history_no_matching_logs),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp)
                            )
                        }
                    }
                } else {
                    items(filteredEntries, key = { it.entryId }) { item ->
                        DoseHistoryLogCard(
                            item = item,
                            summary = summary,
                            activeLocale = activeLocale,
                            timeFormat = timeFormat,
                            context = context
                        )
                    }
                }

                item {
                    Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
                    Spacer(modifier = Modifier.height(32.dp))
                }
            }
        }
    }
}

@Composable
private fun DoseHistoryLogCard(
    item: MedicineDoseHistoryItem,
    summary: MedicineConsumptionSummary,
    activeLocale: Locale,
    timeFormat: com.example.dosezy.data.model.TimeFormat,
    context: android.content.Context
) {
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val (statusLabelRes, statusColor, statusTextColor) = when (item.effectiveStatus) {
        MedicationStatus.TAKEN_ON_TIME -> Triple(
            R.string.analytics_taken_on_time,
            Color(0xFF10B981),
            if (isDarkTheme) Color(0xFF34D399) else Color(0xFF047857)
        )
        MedicationStatus.TAKEN_LATE -> Triple(
            R.string.analytics_taken_late,
            Color(0xFFF59E0B),
            if (isDarkTheme) Color(0xFFFBBF24) else Color(0xFF9A3412)
        )
        MedicationStatus.MISSED -> Triple(
            R.string.status_missed,
            Color(0xFFEF4444),
            if (isDarkTheme) Color(0xFFF87171) else Color(0xFFB91C1C)
        )
        MedicationStatus.SKIPPED -> Triple(
            R.string.status_skipped,
            Color(0xFF6B7280),
            MaterialTheme.colorScheme.onSurfaceVariant
        )
        MedicationStatus.PENDING -> Triple(
            R.string.status_pending,
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.primary
        )
    }

    val displayDateTime = item.takenAt ?: item.scheduledDateTime
    val dateStr = TimeFormatUtils.formatStandardDate(displayDateTime.toLocalDate(), activeLocale)
    val timeStr = TimeFormatUtils.formatTime(displayDateTime, timeFormat, activeLocale, context)
    val doseStr = DosageFormatUtils.formatLocalizedDosageDisplay(item.dosageAmount, summary.medicine.dosageUnit)
        .takeIf { it.isNotBlank() }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp), // Guard: Strict squircle geometry (Rule 12)
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 1.dp,
        border = dosezyStrongBorder()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(statusColor.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when (item.effectiveStatus) {
                                MedicationStatus.TAKEN_ON_TIME -> Icons.Default.CheckCircle
                                MedicationStatus.TAKEN_LATE -> Icons.Default.HourglassTop
                                MedicationStatus.MISSED -> Icons.Default.AlarmOff
                                MedicationStatus.SKIPPED -> Icons.Default.Schedule
                                MedicationStatus.PENDING -> Icons.Default.Medication
                            },
                            contentDescription = null,
                            tint = statusColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "$dateStr, $timeStr",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val scheduledStr = TimeFormatUtils.formatTime(item.scheduledDateTime, timeFormat, activeLocale, context)
                        // Guard: Compare truncated minute+date precision via hasDistinctTakenAt instead of sub-minute LocalTime inequality
                        val detailLine = when {
                            item.isPrn -> listOfNotNull(doseStr, stringResource(R.string.freq_as_needed)).joinToString(" • ")
                            TimeFormatUtils.hasDistinctTakenAt(item.scheduledDateTime, item.takenAt) ->
                                listOfNotNull(doseStr, stringResource(R.string.history_scheduled_at, scheduledStr)).joinToString(" • ")
                            else -> doseStr.orEmpty()
                        }
                        if (detailLine.isNotEmpty()) {
                            Text(
                                text = detailLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Guard: Use 6dp radius on compact inline status badges so vertical ends stay visibly squircle rather than pill-shaped
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = statusColor.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = stringResource(statusLabelRes),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = statusTextColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (!item.skipReason.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = item.skipReason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            // Guard: Strip automated partial stock and retrospective audit tags (canonical and legacy localized) consistently with Home cards (#123, #BUG-RETRO-TAG-LOCALE)
            val cleanedNote = DosageFormatUtils.formatDoseNoteForDisplay(item.doseNotes)
            if (!cleanedNote.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = cleanedNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
