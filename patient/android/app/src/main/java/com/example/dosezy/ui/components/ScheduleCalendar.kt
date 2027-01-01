package com.example.dosezy.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CalendarViewWeek
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.HorizontalRule
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Upcoming
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.R
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.model.ScheduleWithMedicine
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.data.model.getLocalizedDosageDisplay
import com.example.dosezy.data.model.getLocalizedName
import com.example.dosezy.ui.screens.MedicineImage
import com.example.dosezy.ui.theme.dosezyStrongBorder
import com.example.dosezy.utils.DosageFormatUtils
import com.example.dosezy.utils.TimeFormatUtils
import com.example.dosezy.utils.TimeCalculationUtils
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

internal fun formatCalendarMonthYearTitle(
    yearMonth: YearMonth,
    locale: Locale
): String {
    val effectiveLocale = if (locale.language.isNullOrBlank()) Locale.ENGLISH else locale
    // Guard: Avoid java.time TextStyle.FULL_STANDALONE numeric fallback on Android R8/desugar builds by resolving month names via ICU/DateFormatSymbols
    val rawMonth = runCatching {
        java.text.DateFormatSymbols.getInstance(effectiveLocale).months.getOrNull(yearMonth.monthValue - 1)
    }.getOrNull()?.takeIf { it.isNotBlank() && it.any(Char::isLetter) }
        ?: runCatching {
            val cal = java.util.Calendar.getInstance(effectiveLocale).apply {
                set(yearMonth.year, yearMonth.monthValue - 1, 1)
            }
            java.text.SimpleDateFormat("MMMM", effectiveLocale).format(cal.time)
        }.getOrNull()?.takeIf { it.isNotBlank() && it.any(Char::isLetter) }
        ?: java.text.DateFormatSymbols.getInstance(Locale.ENGLISH).months[yearMonth.monthValue - 1]
    val normalizedMonth = rawMonth.trim().replaceFirstChar {
        if (it.isLowerCase()) it.titlecase(effectiveLocale) else it.toString()
    }
    return "$normalizedMonth ${yearMonth.year}"
}

internal fun formatCalendarWeekdayShortLabel(
    dayOfWeek: java.time.DayOfWeek,
    locale: Locale
): String {
    val effectiveLocale = if (locale.language.isNullOrBlank()) Locale.ENGLISH else locale
    val calendarDay = when (dayOfWeek) {
        java.time.DayOfWeek.SUNDAY -> java.util.Calendar.SUNDAY
        java.time.DayOfWeek.MONDAY -> java.util.Calendar.MONDAY
        java.time.DayOfWeek.TUESDAY -> java.util.Calendar.TUESDAY
        java.time.DayOfWeek.WEDNESDAY -> java.util.Calendar.WEDNESDAY
        java.time.DayOfWeek.THURSDAY -> java.util.Calendar.THURSDAY
        java.time.DayOfWeek.FRIDAY -> java.util.Calendar.FRIDAY
        java.time.DayOfWeek.SATURDAY -> java.util.Calendar.SATURDAY
    }
    // Guard: Avoid java.time TextStyle.NARROW_STANDALONE rendering raw weekday numbers (1..7) on Android R8/desugar builds
    val rawLabel = runCatching {
        java.text.DateFormatSymbols.getInstance(effectiveLocale).shortWeekdays.getOrNull(calendarDay)
    }.getOrNull()?.takeIf { it.isNotBlank() && !it.all(Char::isDigit) }
        ?: runCatching {
            val cal = java.util.Calendar.getInstance(effectiveLocale).apply {
                set(java.util.Calendar.DAY_OF_WEEK, calendarDay)
            }
            java.text.SimpleDateFormat("EEE", effectiveLocale).format(cal.time)
        }.getOrNull()?.takeIf { it.isNotBlank() && !it.all(Char::isDigit) }
        ?: java.text.DateFormatSymbols.getInstance(Locale.ENGLISH).shortWeekdays[calendarDay]
    return rawLabel.trim().trimEnd('.').replaceFirstChar {
        if (it.isLowerCase()) it.titlecase(effectiveLocale) else it.toString()
    }
}

internal fun formatScheduleColumnTimeParts(
    formattedTime: String,
    locale: Locale = Locale.getDefault()
): Pair<String, String?> {
    // Guard: Java Regex \s omits Unicode Zs separators (such as ICU \u202F narrow no-break space on Android 14+); include \p{Zs} explicitly
    val parts = formattedTime.trim().split(Regex("[\\s\\p{Zs}]+"), limit = 2)
    val timeMain = parts.firstOrNull().orEmpty()
    val period = parts.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { rawPeriod ->
        when {
            rawPeriod.equals("a.m.", ignoreCase = true) || rawPeriod.equals("am", ignoreCase = true) -> "AM"
            rawPeriod.equals("p.m.", ignoreCase = true) || rawPeriod.equals("pm", ignoreCase = true) -> "PM"
            else -> rawPeriod.uppercase(locale)
        }
    }
    return Pair(timeMain, period)
}

@Composable
fun ScheduleCalendar(
    selectedDate: LocalDate,
    scheduleEntries: List<ScheduleEntry>,
    onDateSelected: (LocalDate) -> Unit,
    modifier: Modifier = Modifier
) {
    // Guard: Default to week strip view with one-tap month view toggle to prevent calendar from consuming half the screen (#F07)
    var isMonthView by rememberSaveable { mutableStateOf(false) }
    var currentMonth by remember { mutableStateOf(YearMonth.from(selectedDate)) }

    val context = LocalContext.current
    val userViewModel: com.example.dosezy.ui.viewmodels.UserViewModel = com.example.dosezy.utils.sharedUserViewModel()
    val currentUser by userViewModel.currentUser.collectAsState()
    val targetLocale = remember(currentUser?.language) {
        com.example.dosezy.utils.LocaleHelper.getLocale(currentUser?.language ?: com.example.dosezy.data.model.Language.SYSTEM, context)
    }
    // Guard: Use region-qualified locale for WeekFields so Sunday/Saturday-first locales never collapse to ISO Monday
    val calendarLocale = remember(currentUser?.language) {
        com.example.dosezy.utils.LocaleHelper.getCalendarLocale(currentUser?.language ?: com.example.dosezy.data.model.Language.SYSTEM, context)
    }
    val firstDayOfWeek = remember(calendarLocale) {
        WeekFields.of(calendarLocale).firstDayOfWeek
    }

    var currentWeekStart by remember(firstDayOfWeek) {
        mutableStateOf(selectedDate.with(TemporalAdjusters.previousOrSame(firstDayOfWeek)))
    }

    // Guard: Synchronize currentMonth and currentWeekStart when selectedDate changes externally (e.g. "Jump to Today" or quick date picker) to prevent stale calendar display
    androidx.compose.runtime.LaunchedEffect(selectedDate, firstDayOfWeek) {
        val targetMonth = YearMonth.from(selectedDate)
        if (currentMonth != targetMonth) {
            currentMonth = targetMonth
        }
        val targetWeekStart = selectedDate.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
        if (currentWeekStart != targetWeekStart) {
            currentWeekStart = targetWeekStart
        }
    }

    val displayedYearMonth = if (isMonthView) {
        currentMonth
    } else {
        YearMonth.from(currentWeekStart.plusDays(3))
    }

    val title = formatCalendarMonthYearTitle(displayedYearMonth, targetLocale)

    Column(modifier = modifier) {
        // Navigation Header with One-Tap View Mode Toggle
        CalendarNavigation(
            title = title,
            isMonthView = isMonthView,
            prevDescription = stringResource(if (isMonthView) R.string.calendar_prev_month else R.string.calendar_prev_week),
            nextDescription = stringResource(if (isMonthView) R.string.calendar_next_month else R.string.calendar_next_week),
            onPrevious = {
                if (isMonthView) {
                    currentMonth = currentMonth.minusMonths(1)
                } else {
                    currentWeekStart = currentWeekStart.minusWeeks(1)
                    currentMonth = YearMonth.from(currentWeekStart.plusDays(3))
                }
            },
            onNext = {
                if (isMonthView) {
                    currentMonth = currentMonth.plusMonths(1)
                } else {
                    currentWeekStart = currentWeekStart.plusWeeks(1)
                    currentMonth = YearMonth.from(currentWeekStart.plusDays(3))
                }
            },
            onToggleViewMode = {
                if (!isMonthView) {
                    currentMonth = YearMonth.from(currentWeekStart.plusDays(3))
                } else {
                    currentWeekStart = selectedDate.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
                }
                isMonthView = !isMonthView
            }
        )

        // Weekday headers
        WeekdayHeaders(
            firstDayOfWeek = firstDayOfWeek,
            targetLocale = targetLocale
        )

        // Calendar Body: Compact Week Strip (default) or Full Month Grid with smooth animation
        AnimatedContent(
            targetState = isMonthView,
            transitionSpec = {
                fadeIn() togetherWith fadeOut()
            },
            label = "calendar_view_mode"
        ) { monthViewActive ->
            if (monthViewActive) {
                CalendarGrid(
                    currentMonth = currentMonth,
                    selectedDate = selectedDate,
                    scheduleEntries = scheduleEntries,
                    missedAfterMinutes = currentUser?.missedAfterMinutes ?: 360,
                    thickerHighlight = currentUser?.thickerCalendarDayHighlight == true,
                    firstDayOfWeek = firstDayOfWeek,
                    onDateSelected = { date ->
                        onDateSelected(date)
                        currentMonth = YearMonth.from(date)
                        currentWeekStart = date.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
                    }
                )
            } else {
                WeekGrid(
                    weekStartDate = currentWeekStart,
                    selectedDate = selectedDate,
                    scheduleEntries = scheduleEntries,
                    missedAfterMinutes = currentUser?.missedAfterMinutes ?: 360,
                    thickerHighlight = currentUser?.thickerCalendarDayHighlight == true,
                    onDateSelected = { date ->
                        onDateSelected(date)
                        currentMonth = YearMonth.from(date)
                    }
                )
            }
        }
    }
}

@Composable
private fun CalendarNavigation(
    title: String,
    isMonthView: Boolean,
    prevDescription: String,
    nextDescription: String,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToggleViewMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onPrevious,
            modifier = Modifier.size(40.dp)
        ) {
            Icon(
                imageVector = Icons.Default.ChevronLeft,
                contentDescription = prevDescription,
                modifier = Modifier
                    .size(26.dp)
                    .mirrorInRtl()
            )
        }

        // Center: Larger clickable Month/Year Title with expand/collapse chevron
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(10.dp))
                .clickable(
                    role = Role.Button,
                    onClickLabel = stringResource(if (isMonthView) R.string.calendar_view_week else R.string.calendar_view_month),
                    onClick = onToggleViewMode
                )
                .padding(horizontal = 6.dp, vertical = 6.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = if (isMonthView) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // View Mode Toggle Pill (One-tap Month/Week)
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                border = dosezyStrongBorder(
                    color = MaterialTheme.colorScheme.primary,
                    width = 1.dp,
                    alpha = 0.45f
                ),
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onToggleViewMode)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = if (isMonthView) Icons.Default.CalendarViewWeek else Icons.Default.CalendarMonth,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(17.dp)
                    )
                    Text(
                        text = if (isMonthView) stringResource(R.string.calendar_view_week) else stringResource(R.string.calendar_view_month),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1
                    )
                }
            }

            IconButton(
                onClick = onNext,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = nextDescription,
                    modifier = Modifier
                        .size(26.dp)
                        .mirrorInRtl()
                )
            }
        }
    }
}

@Composable
private fun WeekdayHeaders(
    firstDayOfWeek: java.time.DayOfWeek = WeekFields.of(java.util.Locale.getDefault()).firstDayOfWeek,
    targetLocale: java.util.Locale = java.util.Locale.getDefault(),
    modifier: Modifier = Modifier
) {
    val weekdays = remember(firstDayOfWeek) {
        (0..6).map { firstDayOfWeek.plus(it.toLong()) }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        weekdays.forEach { day ->
            val shortDayName = formatCalendarWeekdayShortLabel(day, targetLocale)
            val fullDayName = runCatching {
                val calDay = when (day) {
                    java.time.DayOfWeek.SUNDAY -> java.util.Calendar.SUNDAY
                    java.time.DayOfWeek.MONDAY -> java.util.Calendar.MONDAY
                    java.time.DayOfWeek.TUESDAY -> java.util.Calendar.TUESDAY
                    java.time.DayOfWeek.WEDNESDAY -> java.util.Calendar.WEDNESDAY
                    java.time.DayOfWeek.THURSDAY -> java.util.Calendar.THURSDAY
                    java.time.DayOfWeek.FRIDAY -> java.util.Calendar.FRIDAY
                    java.time.DayOfWeek.SATURDAY -> java.util.Calendar.SATURDAY
                }
                java.text.DateFormatSymbols.getInstance(targetLocale).weekdays.getOrNull(calDay)
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: shortDayName
            Text(
                text = shortDayName,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 2.dp, vertical = 4.dp)
                    .semantics { contentDescription = fullDayName },
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                fontSize = 12.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun WeekGrid(
    weekStartDate: LocalDate,
    selectedDate: LocalDate,
    scheduleEntries: List<ScheduleEntry>,
    onDateSelected: (LocalDate) -> Unit,
    missedAfterMinutes: Int = 360,
    thickerHighlight: Boolean = false,
    modifier: Modifier = Modifier
) {
    val entriesByDate = remember(scheduleEntries) {
        scheduleEntries.filter { !it.entryId.startsWith("PRN_") }.groupBy { it.scheduledDateTime.toLocalDate() }
    }

    val daysOfWeek = remember(weekStartDate) {
        (0..6).map { weekStartDate.plusDays(it.toLong()) }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        daysOfWeek.forEach { date ->
            val dayEntries = entriesByDate[date] ?: emptyList()
            val statusColor = getDateStatusColor(dayEntries, missedAfterMinutes)

            Box(
                modifier = Modifier
                    .weight(1f)
                    .aspectRatio(1f)
                    .padding(2.dp)
            ) {
                CalendarDay(
                    day = date.dayOfMonth,
                    isSelected = date == selectedDate,
                    statusColor = statusColor,
                    thickerHighlight = thickerHighlight,
                    onClick = { onDateSelected(date) }
                )
            }
        }
    }
}

@Composable
private fun CalendarGrid(
    currentMonth: YearMonth,
    selectedDate: LocalDate,
    scheduleEntries: List<ScheduleEntry>,
    onDateSelected: (LocalDate) -> Unit,
    missedAfterMinutes: Int = 360,
    thickerHighlight: Boolean = false,
    firstDayOfWeek: java.time.DayOfWeek = WeekFields.of(java.util.Locale.getDefault()).firstDayOfWeek,
    modifier: Modifier = Modifier
) {
    val firstDayOfMonth = currentMonth.atDay(1)
    val daysInMonth = currentMonth.lengthOfMonth()
    val startOffset = (firstDayOfMonth.dayOfWeek.value - firstDayOfWeek.value + 7) % 7

    val entriesByDate = remember(scheduleEntries) {
        scheduleEntries.filter { !it.entryId.startsWith("PRN_") }.groupBy { it.scheduledDateTime.toLocalDate() }
    }

    val totalSlots = startOffset + daysInMonth
    val numWeeks = kotlin.math.ceil(totalSlots / 7.0).toInt().coerceIn(4, 6)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        var dayCounter = 1 - startOffset

        repeat(numWeeks) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                repeat(7) {
                    val currentDay = dayCounter
                    val date = if (currentDay in 1..daysInMonth) {
                        currentMonth.atDay(currentDay)
                    } else {
                        null
                    }

                    val dayEntries = date?.let { currentDate ->
                        entriesByDate[currentDate] ?: emptyList()
                    } ?: emptyList()

                    val statusColor = getDateStatusColor(dayEntries, missedAfterMinutes)

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .padding(2.dp)
                    ) {
                        if (date != null && currentDay in 1..daysInMonth) {
                            CalendarDay(
                                day = currentDay,
                                isSelected = date == selectedDate,
                                statusColor = statusColor,
                                thickerHighlight = thickerHighlight,
                                onClick = { onDateSelected(date) }
                            )
                        } else {
                            Spacer(modifier = Modifier.fillMaxSize())
                        }
                    }
                    dayCounter++
                }
            }
        }
    }
}

// Guard: When thickerCalendarDayHighlight is enabled, every scheduled day receives a full colored frame instead of only an underline
@Composable
private fun CalendarDay(
    day: Int,
    isSelected: Boolean,
    statusColor: Color,
    thickerHighlight: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isColored = statusColor != Color.Transparent
    val backgroundColor = when {
        isSelected -> MaterialTheme.colorScheme.primary
        thickerHighlight && isColored -> statusColor.copy(alpha = 0.12f)
        else -> Color.Transparent
    }
    val textColor = when {
        isSelected -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurface
    }

    val cellBorder = when {
        isSelected && thickerHighlight && isColored -> BorderStroke(2.5.dp, statusColor)
        thickerHighlight && isColored -> BorderStroke(2.dp, statusColor)
        else -> null
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(12.dp))
            .then(if (cellBorder != null) Modifier.border(cellBorder, RoundedCornerShape(12.dp)) else Modifier)
            .background(backgroundColor)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = day.toString(),
                color = textColor,
                fontSize = 20.sp,
                fontWeight = if (thickerHighlight && isColored) FontWeight.ExtraBold else FontWeight.Bold
            )

            // Guard: Always reserve indicator bar slot (2dp spacer + 4dp bar) so all day numbers across all rows remain 100% horizontally aligned whether or not a day has an indicator (#F07)
            Spacer(modifier = Modifier.height(2.dp))
            val showIndicatorBar = isColored && (!thickerHighlight || isSelected)
            Box(
                modifier = Modifier
                    .width(22.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(
                        when {
                            showIndicatorBar && isSelected -> MaterialTheme.colorScheme.onPrimary
                            showIndicatorBar -> statusColor
                            else -> Color.Transparent
                        }
                    )
            )
        }
    }
}

// Guard: Exclude ad-hoc PRN doses from status color resolution to prevent as-needed doses skewing scheduled adherence (#BUG-CALENDAR-PRN)
internal fun getDateStatusColor(entries: List<ScheduleEntry>, missedAfterMinutes: Int = 360): Color {
    val scheduledEntries = entries.filter { !it.entryId.startsWith("PRN_") }
    if (scheduledEntries.isEmpty()) return Color.Transparent

    val hasMissed = scheduledEntries.any { it.status == MedicationStatus.MISSED }
    val hasLate = scheduledEntries.any { it.status == MedicationStatus.TAKEN_LATE }
    val allCompleted = scheduledEntries.all {
        it.status == MedicationStatus.TAKEN_ON_TIME || it.status == MedicationStatus.TAKEN_LATE || it.status == MedicationStatus.SKIPPED
    }
    val hasTaken = scheduledEntries.any {
        it.status == MedicationStatus.TAKEN_ON_TIME || it.status == MedicationStatus.TAKEN_LATE
    }
    val allSkipped = scheduledEntries.all { it.status == MedicationStatus.SKIPPED }

    // Guard: Only flag pending doses as missed (red) after considerMissedAfter threshold; prevents 1-minute-old pending doses from turning the calendar day red
    val now = java.time.LocalDateTime.now()
    val hasPastPending = scheduledEntries.any {
        it.status == MedicationStatus.PENDING &&
                now.isAfter(it.scheduledDateTime) &&
                TimeCalculationUtils.isMissed(it.scheduledDateTime, now, missedAfterMinutes)
    }
    val hasUpcomingPending = scheduledEntries.any { it.status == MedicationStatus.PENDING }

    // Guard: Prioritize pending doses ahead of partial hasLate to prevent partially complete days from rendering Amber settled indicators while untaken doses remain (#BUG-CALENDAR-PARTIAL-PENDING)
    return when {
        hasMissed || hasPastPending -> Color(0xFFEF4444) // Red
        allCompleted && hasLate -> Color(0xFFF59E0B) // Amber (all doses resolved, with late intake)
        allCompleted && hasTaken -> Color(0xFF10B981) // Green (all doses resolved on time)
        allSkipped -> Color(0xFF9CA3AF) // Slate Gray for skipped (neutral)
        hasUpcomingPending -> Color(0xFF6B7280) // Gray for pending / upcoming doses
        hasLate -> Color(0xFFF59E0B) // Amber fallback if day is otherwise resolved
        else -> Color(0xFF6B7280) // Gray for pending
    }
}

// In ScheduleCalendar.kt, update the ScheduleList composable:
@Composable
fun ScheduleList(
    scheduleWithMedicine: List<ScheduleWithMedicine>,
    timeFormat: TimeFormat, // time format parameter
    modifier: Modifier = Modifier,
    lateAfter: Int = 180,
    missedAfter: Int = 360
) {
    LazyColumn(
        modifier = modifier
    ) {
        items(scheduleWithMedicine, key = { it.scheduleEntry.entryId }) { item ->
            ScheduleListItem(
                scheduleWithMedicine = item,
                timeFormat = timeFormat, // Pass to list item
                lateAfter = lateAfter,
                missedAfter = missedAfter,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScheduleListItem(
    scheduleWithMedicine: ScheduleWithMedicine,
    timeFormat: TimeFormat, // time format parameter
    targetLocale: java.util.Locale = java.util.Locale.getDefault(),
    lateAfter: Int = 180,
    missedAfter: Int = 360,
    now: java.time.LocalDateTime = java.time.LocalDateTime.now(),
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val entry = scheduleWithMedicine.scheduleEntry
    val medicine = scheduleWithMedicine.medicine
    val context = androidx.compose.ui.platform.LocalContext.current

    // Status Indicator: Clear set of states (Taken, Late, Missed, Partial, Upcoming, Skipped)
    val isPassed = now.isAfter(entry.scheduledDateTime)
    val isTaken = entry.status == MedicationStatus.TAKEN_ON_TIME || entry.status == MedicationStatus.TAKEN_LATE
    val isSkipped = entry.status == MedicationStatus.SKIPPED
    val isMissed = entry.status == MedicationStatus.MISSED || (!isTaken && !isSkipped && isPassed && TimeCalculationUtils.isMissed(entry.scheduledDateTime, now, missedAfter))
    val isPartial = isTaken && (entry.doseNotes?.contains("[Partial Stock:") == true)
    // Guard: Only flag pending doses as late after lateAfter grace threshold elapses; prevents 1-minute-old pending doses from prematurely showing as Late (#BUG-SCHEDULE-LATE)
    val isLate = (entry.status == MedicationStatus.TAKEN_LATE && !isPartial) ||
            (!isTaken && !isSkipped && isPassed && !isMissed && TimeCalculationUtils.isLate(entry.scheduledDateTime, now, lateAfter, missedAfter))

    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val partialAccent = com.example.dosezy.ui.theme.DosezySemanticColors.cyanText(isDarkTheme)
    val (icon, color, statusText) = when {
        isPartial -> Triple(
            Icons.Default.PieChart,
            partialAccent,
            androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.status_partial)
        )
        isTaken && !isLate -> Triple(
            Icons.Default.Done,
            com.example.dosezy.ui.theme.DosezySemanticColors.greenText(isDarkTheme),
            androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.status_taken)
        )
        isLate -> Triple(
            Icons.Default.HourglassTop,
            com.example.dosezy.ui.theme.DosezySemanticColors.amberText(isDarkTheme),
            androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.status_late)
        )
        isMissed -> Triple(
            Icons.Default.Close,
            com.example.dosezy.ui.theme.DosezySemanticColors.redText(isDarkTheme),
            androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.status_missed)
        )
        isSkipped -> Triple(
            Icons.Default.FastForward,
            com.example.dosezy.ui.theme.DosezySemanticColors.slateText(isDarkTheme),
            androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.status_skipped)
        )
        else -> Triple(
            Icons.Default.Upcoming,
            com.example.dosezy.ui.theme.DosezySemanticColors.slateText(isDarkTheme),
            androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.status_upcoming)
        )
    }

    val isLocked = entry.scheduledDateTime.isBefore(now.minusHours(48))
    // Guard: Cleanly format dose notes, phrasing partial doses as "Took X of Y" without raw debug bracket tags
    val displayNotes = com.example.dosezy.utils.DosageFormatUtils.formatDoseNoteForDisplay(entry.doseNotes)
    val formattedTime = TimeFormatUtils.formatTime(entry.scheduledDateTime, timeFormat, targetLocale, context)
    val (timeMainText, timePeriodText) = formatScheduleColumnTimeParts(formattedTime, targetLocale)

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Time column keeps exact 56.dp total footprint (52.dp text + 4.dp spacer) so larger digits & uppercase AM/PM never clip
        Column(
            modifier = Modifier.width(52.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = timeMainText,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp,
                    lineHeight = 20.sp,
                    letterSpacing = (-0.3).sp
                ),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                softWrap = false,
                maxLines = 1
            )
            if (timePeriodText != null) {
                Text(
                    text = timePeriodText,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        letterSpacing = 0.2.sp
                    ),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                    softWrap = false,
                    maxLines = 1
                )
            }
        }
        Spacer(modifier = Modifier.width(4.dp))

        // Medicine Card Surface
        Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = 3.dp,
            border = dosezyStrongBorder()
        ) {
            EqualHeightTrailingRow(
                trailingWidth = if (onClick != null) 126.dp else 102.dp,
                trailingSpacing = 10.dp,
                minRowHeight = 52.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (onClick != null) {
                            Modifier.clickable(onClick = onClick)
                        } else Modifier
                    )
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                mainContent = {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Medication Icon with image & pill visual support
                        MedicineImage(
                            imageUri = medicine?.imageUri,
                            pillShape = medicine?.pillShape,
                            pillColor = medicine?.pillColor,
                            modifier = Modifier.size(48.dp)
                        )

                        Spacer(modifier = Modifier.width(12.dp))

                        // Medication Info: Name + Note alongside with wrapping, Dosage underneath
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = medicine?.medicationName ?: stringResource(R.string.unknown_medicine),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.align(Alignment.CenterVertically)
                                )
                                if (!medicine?.notes.isNullOrBlank()) {
                                    MedicationNoteChip(
                                        note = medicine?.notes,
                                        maxLines = 2,
                                        modifier = Modifier.align(Alignment.CenterVertically)
                                    )
                                }
                            }
                            val dosageStr = medicine?.getLocalizedDosageDisplay(
                                entry.scheduledDateTime.toLocalTime(),
                                entry.dosage,
                                dateTime = entry.scheduledDateTime
                            )
                            val dosageAndForm = if (medicine == null) {
                                stringResource(R.string.unknown_dosage)
                            } else {
                                DosageFormatUtils.formatDosageWithForm(
                                    dosageDisplay = dosageStr ?: "",
                                    formName = medicine.medicationForm?.getLocalizedName()
                                )
                            }
                            if (dosageAndForm.isNotBlank()) {
                                Text(
                                    text = dosageAndForm,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                },
                trailingContent = {
                    Row(
                        modifier = Modifier.fillMaxHeight(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val recordedTakenAt = entry.takenAt
                        val takenStatusText = if (isTaken && recordedTakenAt != null) {
                            val formattedTakenAt = TimeFormatUtils.formatTakenAtDisplay(
                                scheduledDateTime = entry.scheduledDateTime,
                                takenAt = recordedTakenAt,
                                timeFormat = timeFormat,
                                locale = targetLocale,
                                context = context
                            )
                            stringResource(R.string.dose_taken_at_format, formattedTakenAt)
                        } else {
                            statusText
                        }

                        // Uniform-width, full-height Status badge showing "Taken at [time]" when taken plus optional skip/note
                        Surface(
                            modifier = Modifier
                                .width(102.dp)
                                .fillMaxHeight(),
                            shape = RoundedCornerShape(10.dp),
                            color = color.copy(alpha = 0.15f),
                            border = dosezyStrongBorder(color = color, width = 1.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = color,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = takenStatusText,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = if (isTaken && recordedTakenAt != null) 10.sp else 11.sp,
                                            lineHeight = 13.sp
                                        ),
                                        fontWeight = FontWeight.Bold,
                                        color = color,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isSkipped && !entry.skipReason.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "⏭️ ${entry.skipReason}",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 9.sp,
                                            lineHeight = 11.sp
                                        ),
                                        color = color,
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (!displayNotes.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "💬 $displayNotes",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 9.sp,
                                            lineHeight = 11.sp
                                        ),
                                        color = if (isPartial) partialAccent else color,
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        if (onClick != null) {
                            Icon(
                                imageVector = if (isLocked) Icons.Default.Lock else Icons.Default.ChevronRight,
                                contentDescription = if (isLocked) {
                                    androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.schedule_dose_locked_badge)
                                } else {
                                    androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.schedule_tap_to_manage)
                                },
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (isLocked) 0.4f else 0.6f),
                                modifier = if (isLocked) Modifier.size(18.dp) else Modifier.size(18.dp).mirrorInRtl()
                            )
                        }
                    }
                }
            )
        }
    }
}


@Composable
private fun StatusItem(
    icon: ImageVector,
    title: String,
    description: String,
    color: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .background(color.copy(alpha = 0.2f), MaterialTheme.shapes.medium)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(32.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = color
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = color.copy(alpha = 0.8f)
                )
            }
        }
        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = color,
            modifier = Modifier.mirrorInRtl()
        )
    }
}