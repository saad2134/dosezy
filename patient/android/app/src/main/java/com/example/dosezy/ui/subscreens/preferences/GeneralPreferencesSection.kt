/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.subscreens.preferences

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.dosezy.R
import com.example.dosezy.data.model.Language
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.data.model.User
import com.example.dosezy.data.model.WeekendDays
import com.example.dosezy.ui.components.PreferenceItem
import com.example.dosezy.utils.LocaleHelper
import com.example.dosezy.utils.TimeFormatUtils

fun LazyListScope.generalPreferencesSection(
    currentUser: User?,
    onLanguageClick: () -> Unit,
    onTimeFormatClick: () -> Unit,
    onWeekendDaysClick: () -> Unit = {},
    searchQuery: String = "",
    showHeader: Boolean = true
) {
    val query = searchQuery.trim()

    item {
        val context = androidx.compose.ui.platform.LocalContext.current
        val sysLangName = LocaleHelper.getSystemLanguageDisplayName(context)
        val langTitle = stringResource(R.string.pref_language)
        val langValue = currentUser?.language?.let {
            when (it) {
                Language.SYSTEM -> "${stringResource(R.string.system_default)} ($sysLangName)"
                Language.ENGLISH -> "English"
                Language.SPANISH -> "Español"
                Language.HINDI -> "हिन्दी"
                Language.CHINESE -> "中文"
                Language.PORTUGUESE -> "Português"
                Language.ARABIC -> "العربية"
                Language.FRENCH -> "Français"
                Language.GERMAN -> "Deutsch"
                Language.JAPANESE -> "日本語"
                Language.RUSSIAN -> "Русский"
                Language.ITALIAN -> "Italiano"
                Language.BENGALI -> "বাংলা"
            }
        } ?: "${stringResource(R.string.system_default)} ($sysLangName)"

        val sysTimeFormatName = if (TimeFormatUtils.is24Hour(TimeFormat.SYSTEM, context)) {
            stringResource(R.string.time_format_24)
        } else {
            stringResource(R.string.time_format_12)
        }
        val timeFormatTitle = stringResource(R.string.pref_time_format)
        val timeFormatValue = when (currentUser?.timeFormat ?: TimeFormat.SYSTEM) {
            TimeFormat.SYSTEM -> "${stringResource(R.string.system_default)} ($sysTimeFormatName)"
            TimeFormat.HOUR_12 -> stringResource(R.string.time_format_12)
            TimeFormat.HOUR_24 -> stringResource(R.string.time_format_24)
        }

        val matchesLang = query.isEmpty() ||
            langTitle.contains(query, ignoreCase = true) ||
            langValue.contains(query, ignoreCase = true)
        val matchesTimeFormat = query.isEmpty() ||
            timeFormatTitle.contains(query, ignoreCase = true) ||
            timeFormatValue.contains(query, ignoreCase = true)

        val userLocale = LocaleHelper.getLocale(currentUser?.language ?: Language.SYSTEM, context)
        val sysWeekendPair = when (TimeFormatUtils.resolveWeekendDaysOption(WeekendDays.SYSTEM, userLocale)) {
            WeekendDays.FRI_SAT -> stringResource(R.string.weekend_days_fri_sat_short)
            else -> stringResource(R.string.weekend_days_sat_sun_short)
        }
        val weekendTitle = stringResource(R.string.pref_weekend_days)
        val weekendValue = when (currentUser?.weekendDays ?: WeekendDays.SYSTEM) {
            WeekendDays.SYSTEM -> "${stringResource(R.string.system_default)} ($sysWeekendPair)"
            WeekendDays.SAT_SUN -> stringResource(R.string.weekend_days_sat_sun)
            WeekendDays.FRI_SAT -> stringResource(R.string.weekend_days_fri_sat)
        }
        val matchesWeekendDays = query.isEmpty() ||
            weekendTitle.contains(query, ignoreCase = true) ||
            weekendValue.contains(query, ignoreCase = true)

        if (matchesLang || matchesTimeFormat || matchesWeekendDays) {
            Column {
                if (showHeader) {
                    Text(
                        text = stringResource(R.string.pref_section_general),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp)
                    )
                }
                if (matchesLang) {
                    PreferenceItem(
                        title = langTitle,
                        currentValue = langValue,
                        iconName = "language",
                        onClick = onLanguageClick
                    )
                }
                if (matchesTimeFormat) {
                    PreferenceItem(
                        title = timeFormatTitle,
                        currentValue = timeFormatValue,
                        iconName = "schedule",
                        onClick = onTimeFormatClick
                    )
                }
                if (matchesWeekendDays) {
                    PreferenceItem(
                        title = weekendTitle,
                        currentValue = weekendValue,
                        iconName = "calendar_today",
                        onClick = onWeekendDaysClick
                    )
                }
            }
        }
    }
}
