package com.example.dosezy.ui.subscreens

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlarmOff
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.dosezy.ui.theme.dosezyStrongBorder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.example.dosezy.R
import com.example.dosezy.ui.components.TopBar
import com.example.dosezy.ui.components.navigateSafely
import com.example.dosezy.ui.viewmodels.AdherenceRange
import com.example.dosezy.ui.viewmodels.AnalyticsViewModel
import com.example.dosezy.ui.viewmodels.DayStat
import com.example.dosezy.ui.viewmodels.RangeAdherenceData
import com.example.dosezy.utils.sharedAnalyticsViewModel
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@RequiresApi(Build.VERSION_CODES.O)
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AnalyticsScreen(
    navController: NavController,
    analyticsViewModel: AnalyticsViewModel = sharedAnalyticsViewModel()
) {
    val uiState by analyticsViewModel.uiState.collectAsState()
    // Guard: Refresh LocalDate.now()/LocalDateTime.now() analytics windows whenever AnalyticsScreen opens
    LaunchedEffect(Unit) {
        analyticsViewModel.refresh()
    }
    val currentUser = uiState.currentUser
    val selectedData = uiState.selectedData
    val breakdown = uiState.breakdown

    val context = androidx.compose.ui.platform.LocalContext.current
    val currentLang = currentUser?.language ?: com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context)
    val activeLocale = remember(currentLang, context) { com.example.dosezy.utils.LocaleHelper.getLocale(currentLang, context) }

    // Guard: Format earliest date using user's active in-app language locale instead of device system default
    val sinceString = if (uiState.earliestDate != null) {
        val formatter = remember(activeLocale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(activeLocale) }
        stringResource(R.string.analytics_using_since, uiState.earliestDate!!.format(formatter))
    } else {
        stringResource(R.string.analytics_using_today)
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopBar(
                navController = navController,
                currentUser = currentUser,
                title = stringResource(R.string.analytics_title),
                showBackButton = true,
                actions = {}
            )
        }
    ) { paddingValues ->
        if (uiState.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(paddingValues),
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.material3.CircularProgressIndicator(
                    color = Color(0xFF1193D4),
                    strokeWidth = 3.dp
                )
            }
        } else {
            val histories = uiState.medicineHistories
            var scopeFilter by androidx.compose.runtime.saveable.rememberSaveable(
                currentUser?.userId,
                stateSaver = com.example.dosezy.utils.FormStateSavers.enumSaver(MedicineHistoryScopeFilter.ALL)
            ) { mutableStateOf(MedicineHistoryScopeFilter.ALL) }
            val hasBothActiveAndDiscontinued = remember(histories) {
                histories.any { !it.medicine.isArchived } && histories.any { it.medicine.isArchived }
            }
            val visibleHistories = remember(histories, scopeFilter) {
                when (scopeFilter) {
                    MedicineHistoryScopeFilter.ALL -> histories
                    MedicineHistoryScopeFilter.ACTIVE -> histories.filter { !it.medicine.isArchived }
                    MedicineHistoryScopeFilter.DISCONTINUED -> histories.filter { it.medicine.isArchived }
                }
            }

            if (uiState.isEmpty && histories.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(paddingValues)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    AnalyticsEmptyStateCard()
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(paddingValues)
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item {
                        Spacer(modifier = Modifier.height(4.dp))
                    }

                    if (uiState.isEmpty) {
                        item {
                            AnalyticsEmptyStateCard()
                        }
                    } else {
                        // 1. Unified Adherence Card combining main progress ring, range selector, and at-a-glance period breakdown
                        item {
                            UnifiedAdherenceCard(
                                rangeDataList = uiState.rangeDataList,
                                selectedRange = uiState.selectedRange,
                                selectedData = selectedData,
                                sinceText = sinceString,
                                onSelectRange = { range -> analyticsViewModel.selectRange(range) }
                            )
                        }

                        // 3. 2x2 Metric Breakdown Grid: IntrinsicSize.Max + fillMaxHeight equalizes sibling card heights (#21) & accessible colors (#5)
                        item {
                            val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
                            val greenColor = com.example.dosezy.ui.theme.DosezySemanticColors.greenText(isDarkTheme)
                            val amberColor = com.example.dosezy.ui.theme.DosezySemanticColors.amberText(isDarkTheme)
                            val redColor = com.example.dosezy.ui.theme.DosezySemanticColors.redText(isDarkTheme)
                            val slateColor = com.example.dosezy.ui.theme.DosezySemanticColors.slateText(isDarkTheme)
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
                                        title = stringResource(R.string.analytics_taken_on_time),
                                        value = "${breakdown.takenOnTime}",
                                        subtitle = if (breakdown.totalDecided > 0) "${((breakdown.takenOnTime.toDouble() / breakdown.totalDecided) * 100).toInt()}%" else "0%",
                                        icon = Icons.Default.CheckCircle,
                                        color = greenColor,
                                        bgColor = greenColor.copy(alpha = 0.12f)
                                    )
                                    StatCard(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(),
                                        title = stringResource(R.string.analytics_taken_late),
                                        value = "${breakdown.takenLate}",
                                        subtitle = if (breakdown.totalDecided > 0) "${((breakdown.takenLate.toDouble() / breakdown.totalDecided) * 100).toInt()}%" else "0%",
                                        icon = Icons.Default.HourglassTop,
                                        color = amberColor,
                                        bgColor = amberColor.copy(alpha = 0.12f)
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
                                        title = stringResource(R.string.analytics_missed_doses),
                                        value = "${breakdown.missed}",
                                        subtitle = if (breakdown.totalDecided > 0) "${((breakdown.missed.toDouble() / breakdown.totalDecided) * 100).toInt()}%" else "0%",
                                        icon = Icons.Default.AlarmOff,
                                        color = redColor,
                                        bgColor = redColor.copy(alpha = 0.12f)
                                    )
                                    StatCard(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(),
                                        title = stringResource(R.string.analytics_skipped_doses),
                                        value = "${breakdown.skipped}",
                                        subtitle = if (breakdown.totalEntries > 0) "${((breakdown.skipped.toDouble() / breakdown.totalEntries) * 100).toInt()}%" else "0%",
                                        icon = Icons.Default.Schedule,
                                        color = slateColor,
                                        bgColor = slateColor.copy(alpha = 0.12f)
                                    )
                                }

                                StatCard(
                                    modifier = Modifier.fillMaxWidth(),
                                    title = stringResource(R.string.analytics_total_doses),
                                    value = "${breakdown.totalEntries}",
                                    subtitle = stringResource(R.string.status_taken) + ": ${breakdown.totalTaken}",
                                    icon = Icons.Default.Medication,
                                    color = MaterialTheme.colorScheme.primary,
                                    bgColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                )
                            }
                        }

                        // 4. Weekly Adherence Trend Visual
                        item {
                            WeeklyTrendCard(past7Days = uiState.past7Days)
                        }

                        // 5. Personalized Insights Banner
                        item {
                            InsightCard(
                                adherenceRate = selectedData.rate,
                                totalEntries = breakdown.totalEntries,
                                decidedCount = breakdown.totalDecided
                            )
                        }
                    }

                    // 6. Per-Medicine Consumption History Section (#171)
                    if (histories.isNotEmpty()) {
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.history_section_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (hasBothActiveAndDiscontinued) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        val filters = listOf(
                                            MedicineHistoryScopeFilter.ALL to R.string.range_all,
                                            MedicineHistoryScopeFilter.ACTIVE to R.string.history_status_active,
                                            MedicineHistoryScopeFilter.DISCONTINUED to R.string.history_status_discontinued
                                        )
                                        filters.forEach { (filter, labelRes) ->
                                            val selected = scopeFilter == filter
                                            // Guard: Keep filter badges crisp 8dp squircles with >=48dp touch height and borderless/bordered parity (#6, #19, Rule 12)
                                            Surface(
                                                onClick = { scopeFilter = filter },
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
                        }

                        items(visibleHistories, key = { "history_${it.medicine.medicineId}" }) { summary ->
                            MedicineConsumptionSummaryCard(
                                summary = summary,
                                activeLocale = activeLocale,
                                onClick = {
                                    navController.navigateSafely("medicine_history/${summary.medicine.medicineId}")
                                }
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
}

@Composable
private fun AnalyticsEmptyStateCard() {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        border = dosezyStrongBorder(),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // Squircle empty state icon frame
            val emptyIconBorder = dosezyStrongBorder(color = MaterialTheme.colorScheme.primary, width = 1.dp)
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                    .then(if (emptyIconBorder != null) Modifier.border(emptyIconBorder, RoundedCornerShape(18.dp)) else Modifier),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.BarChart,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(34.dp)
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.analytics_empty_title),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.analytics_empty_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UnifiedAdherenceCard(
    rangeDataList: List<RangeAdherenceData>,
    selectedRange: AdherenceRange,
    selectedData: RangeAdherenceData,
    sinceText: String,
    onSelectRange: (AdherenceRange) -> Unit
) {
    val animatedProgress by animateFloatAsState(
        targetValue = (selectedData.rate / 100f).coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 600),
        label = "AdherenceProgress"
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 2.dp,
        border = dosezyStrongBorder()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Horizontal Segmented Time Range Selector Pills (All Tab at far right):
            // Note: ALL shows sub-ring breakdown charts across all ranges/dosages, whereas TOTAL displays a single ring chart for all-time adherence.
            val sortedTabs = remember(rangeDataList) {
                rangeDataList.filter { it.range != AdherenceRange.ALL } + rangeDataList.filter { it.range == AdherenceRange.ALL }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                sortedTabs.forEach { rData ->
                    val isSelected = rData.range == selectedRange
                    // Guard: Keep range selector chips 8dp squircles with strong-border parity (Rule 12)
                    Surface(
                        onClick = { onSelectRange(rData.range) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        shape = RoundedCornerShape(8.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = if (isSelected) null else dosezyStrongBorder()
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(rData.range.stringResId),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            if (selectedRange == AdherenceRange.ALL) {
                // ALL Tab: Show ONLY mini rings breakdown row ABOVE the sinceText badge
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    border = dosezyStrongBorder()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = stringResource(R.string.adherence_by_period),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(bottom = 10.dp)
                        )

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // Guard: Exclude AdherenceRange.TOTAL so only distinct sub-periods are rendered without duplicate all-time ring (#BUG-ANALYTICS-TOTAL-RING)
                            rangeDataList.filter { it.range != AdherenceRange.ALL && it.range != AdherenceRange.TOTAL }.forEach { rData ->
                                val ringColor = when {
                                    rData.rate >= 80 -> Color(0xFF10B981)
                                    rData.rate >= 50 -> Color(0xFFF59E0B)
                                    else -> MaterialTheme.colorScheme.primary
                                }

                                Surface(
                                    modifier = Modifier
                                        .width(96.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { onSelectRange(rData.range) },
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                                    border = dosezyStrongBorder(width = 1.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Text(
                                            text = stringResource(rData.range.stringResId),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1
                                        )

                                        Spacer(modifier = Modifier.height(6.dp))

                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.size(50.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                progress = 1f,
                                                modifier = Modifier.size(50.dp),
                                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                                                strokeWidth = 5.dp
                                            )
                                            CircularProgressIndicator(
                                                progress = (rData.rate / 100f).coerceIn(0f, 1f),
                                                modifier = Modifier.size(50.dp),
                                                color = ringColor,
                                                strokeWidth = 5.dp,
                                                strokeCap = StrokeCap.Round
                                            )
                                            Text(
                                                text = "${rData.rate}%",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            } else {
                // Specific Period Tabs: Central Big Progress Ring
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(135.dp)
                ) {
                    CircularProgressIndicator(
                        progress = 1f,
                        modifier = Modifier.size(135.dp),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                        strokeWidth = 12.dp
                    )
                    val ringColor = when {
                        selectedData.rate >= 80 -> Color(0xFF10B981)
                        selectedData.rate >= 50 -> Color(0xFFF59E0B)
                        else -> MaterialTheme.colorScheme.primary
                    }
                    CircularProgressIndicator(
                        progress = animatedProgress,
                        modifier = Modifier.size(135.dp),
                        color = ringColor,
                        strokeWidth = 12.dp,
                        strokeCap = StrokeCap.Round
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "${selectedData.rate}%",
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${selectedData.takenCount}/${selectedData.decidedCount}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 11.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = stringResource(selectedData.range.stringResId) + " " + stringResource(R.string.analytics_adherence_rate),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Text(
                    text = stringResource(R.string.analytics_adherence_sub),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 2.dp)
                )

                Spacer(modifier = Modifier.height(10.dp))
            }

            // Subtitle: Using Dosezy since...
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                border = dosezyStrongBorder(color = MaterialTheme.colorScheme.primary, width = 1.dp)
            ) {
                Text(
                    text = sinceText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
fun StatCard(
    modifier: Modifier = Modifier,
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    color: Color,
    bgColor: Color
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 2.dp,
        border = dosezyStrongBorder()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Squircle stat card icon frame
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(bgColor),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = color,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = color
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
        }
    }
}

@RequiresApi(Build.VERSION_CODES.O)
@Composable
fun WeeklyTrendCard(past7Days: List<DayStat>) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 2.dp,
        border = dosezyStrongBorder()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.analytics_weekly_overview),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Icon(
                    imageVector = Icons.Default.TrendingUp,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                past7Days.forEach { stat ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(1f)
                    ) {
                        // Guard: Show placeholder '-' when 0 doses have come due yet rather than false 0% compliance (#BUG-ANALYTICS-DECIDED)
                        Text(
                            text = if (stat.decided > 0) "${stat.rate}%" else "-",
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (stat.decided > 0 && stat.rate >= 80) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        // Vertical Bar
                        Box(
                            modifier = Modifier
                                .width(18.dp)
                                .height(56.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            val barFill = if (stat.decided > 0) (stat.rate / 100f).coerceIn(0.15f, 1f) else 0f
                            if (barFill > 0f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height((56 * barFill).dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(
                                            if (stat.rate >= 80) Color(0xFF10B981)
                                            else if (stat.rate >= 50) Color(0xFFF59E0B)
                                            else MaterialTheme.colorScheme.primary
                                        )
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Text(
                            text = stat.dayLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 11.sp,
                            fontWeight = if (stat.date == LocalDate.now()) FontWeight.Bold else FontWeight.Normal,
                            color = if (stat.date == LocalDate.now()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun InsightCard(adherenceRate: Int, totalEntries: Int, decidedCount: Int = totalEntries) {
    // Guard: Show onboarding prompt when decidedCount == 0 so future/skipped-only schedules do not display an amber warning at 0%
    val (insightText, insightColor) = when {
        decidedCount == 0 -> Pair(
            stringResource(R.string.analytics_insights_start),
            MaterialTheme.colorScheme.primary
        )
        adherenceRate >= 80 -> Pair(
            stringResource(R.string.analytics_insights_excellent),
            Color(0xFF10B981)
        )
        else -> Pair(
            stringResource(R.string.analytics_insights_good),
            Color(0xFFF59E0B)
        )
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = insightColor.copy(alpha = 0.1f),
        border = dosezyStrongBorder(color = insightColor)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Squircle insight icon frame
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(insightColor.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Insights,
                    contentDescription = null,
                    tint = insightColor,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.analytics_insights_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = insightText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}
