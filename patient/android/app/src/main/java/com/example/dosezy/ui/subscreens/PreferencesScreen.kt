/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.subscreens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import com.example.dosezy.ui.theme.LocalStrongBorders
import com.example.dosezy.ui.theme.dosezySearchBorderColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.example.dosezy.R
import com.example.dosezy.data.model.AlarmSound
import com.example.dosezy.data.model.Language
import com.example.dosezy.data.model.NotificationIconStyle
import com.example.dosezy.data.model.Theme
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.data.model.User
import com.example.dosezy.data.model.WeekendDays
import com.example.dosezy.ui.components.TopBar
import com.example.dosezy.ui.subscreens.preferences.AlarmDurationSelectionDialog
import com.example.dosezy.ui.subscreens.preferences.AlarmSoundSelectionDialog
import com.example.dosezy.ui.subscreens.preferences.IntakeDurationSelectionDialog
import com.example.dosezy.ui.subscreens.preferences.LanguageSelectionDialog
import com.example.dosezy.ui.subscreens.preferences.LateAfterSelectionDialog
import com.example.dosezy.ui.subscreens.preferences.MissedAfterSelectionDialog
import com.example.dosezy.ui.subscreens.preferences.NotificationIconStyleSelectionDialog
import com.example.dosezy.ui.subscreens.preferences.PreferenceSection
import com.example.dosezy.ui.subscreens.preferences.PreferenceSectionCard
import com.example.dosezy.ui.subscreens.preferences.ReminderTypeSelectionDialog
import com.example.dosezy.ui.subscreens.preferences.ResetPreferencesCard
import com.example.dosezy.ui.subscreens.preferences.ResetPreferencesConfirmationDialog
import com.example.dosezy.ui.subscreens.preferences.SnoozeSelectionDialog
import com.example.dosezy.ui.subscreens.preferences.ThemeSelectionDialog
import com.example.dosezy.ui.subscreens.preferences.TimeFormatSelectionDialog
import com.example.dosezy.ui.subscreens.preferences.WeekendDaysSelectionDialog
import com.example.dosezy.ui.subscreens.preferences.appearancePreferencesSection
import com.example.dosezy.ui.subscreens.preferences.doseTrackingPreferencesSection
import com.example.dosezy.ui.subscreens.preferences.generalPreferencesSection
import com.example.dosezy.ui.subscreens.preferences.hasModifiedPreferences
import com.example.dosezy.ui.subscreens.preferences.notificationAlarmPreferencesSection
import com.example.dosezy.ui.subscreens.preferences.preferenceSectionResetFooter
import com.example.dosezy.ui.subscreens.preferences.withResetPreferences
import com.example.dosezy.ui.viewmodels.UserViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.example.dosezy.utils.LocaleHelper
import com.example.dosezy.utils.sharedUserViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreferencesScreen(navController: NavController) {
    val userViewModel: UserViewModel = sharedUserViewModel()
    val currentUser by userViewModel.currentUser.collectAsState()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    // Guard: Use rememberSaveable so language or dark-mode Activity recreation keeps the active section and search query (#154)
    var searchQuery by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var selectedSection by androidx.compose.runtime.saveable.rememberSaveable(
        stateSaver = com.example.dosezy.utils.FormStateSavers.nullableEnumSaver<PreferenceSection>()
    ) { mutableStateOf<PreferenceSection?>(null) }

    // Intercept back navigation when zoomed into a section or searching
    BackHandler(enabled = selectedSection != null || searchQuery.isNotEmpty()) {
        if (searchQuery.isNotEmpty()) {
            searchQuery = ""
        } else {
            selectedSection = null
        }
    }

    // State for showing dialogs (persisted across rotation/theme/locale recreation)
    var showThemeDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showNotificationIconDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showTimeFormatDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showLateAfterDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showMissedAfterDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showSnoozeDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showAlarmSoundDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showAlarmDurationDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showLanguageDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showWeekendDaysDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showNaggingIntervalDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showNaggingRepeatsDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showIntakeDurationDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showReminderTypeDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showResetDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var resetTargetSection by androidx.compose.runtime.saveable.rememberSaveable(
        stateSaver = com.example.dosezy.utils.FormStateSavers.nullableEnumSaver<PreferenceSection>()
    ) { mutableStateOf<PreferenceSection?>(null) }

    val performPreferencesReset: (PreferenceSection?) -> Unit = { targetSection ->
        val userSnapshot = currentUser
        if (userSnapshot != null) {
            val oldCustomPath = userSnapshot.customAlarmSoundPath
            val shouldCancelSafeguard = targetSection == null || targetSection == PreferenceSection.DOSE_TRACKING
            val shouldCleanCustomAudio = (targetSection == null || targetSection == PreferenceSection.NOTIFICATIONS) && oldCustomPath != null
            val resetToastMessage = context.getString(R.string.pref_reset_done)
            // Guard: Reset app_prefs lockscreen_details_enabled alongside Room User column so receiver fallbacks stay synced (#BUG-PREF-RESET-LOCKSCREEN)
            if (targetSection == null || targetSection == PreferenceSection.NOTIFICATIONS) {
                context.getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean("lockscreen_details_enabled", true)
                    .apply()
            }
            userViewModel.updateCurrentUser(
                onComplete = {
                    if (shouldCleanCustomAudio) {
                        // Guard: Delete orphaned custom alarm sound on IO only after Room update commits (#170)
                        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                            com.example.dosezy.utils.SoundUtils.deleteCustomAudio(context, oldCustomPath)
                        }
                    }
                    android.widget.Toast.makeText(context, resetToastMessage, android.widget.Toast.LENGTH_SHORT).show()
                }
            ) { user ->
                user.withResetPreferences(targetSection)
            }
            if (shouldCancelSafeguard) {
                com.example.dosezy.notifications.IntakeSafeguardManager.cancelCountdown(context)
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopBar(
                navController = navController,
                currentUser = currentUser,
                title = if (selectedSection != null && searchQuery.isBlank()) {
                    stringResource(selectedSection!!.titleRes)
                } else {
                    stringResource(R.string.pref_title)
                },
                showBackButton = true,
                onBackClick = if (selectedSection != null || searchQuery.isNotEmpty()) {
                    {
                        if (searchQuery.isNotEmpty()) {
                            searchQuery = ""
                        } else {
                            selectedSection = null
                        }
                    }
                } else null,
                actions = {}
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            // Squircle Search Bar at the top (#154, Rule 12)
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 0.dp)
                    .shadow(
                        elevation = if (LocalStrongBorders.current) 0.dp else 2.dp,
                        shape = RoundedCornerShape(12.dp)
                    ),
                placeholder = {
                    Text(
                        text = stringResource(R.string.pref_search_hint),
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(
                                imageVector = Icons.Default.Clear,
                                contentDescription = stringResource(R.string.search_clear),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = dosezySearchBorderColor(),
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface
                )
            )

            // When searching: search across all sections with section headings (#154)
            if (searchQuery.isNotBlank()) {
                val hasMatches = hasAnyPreferenceMatches(searchQuery, currentUser)
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding(),
                    contentPadding = PaddingValues(top = 12.dp)
                ) {
                    if (!hasMatches) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.pref_empty_search, searchQuery),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else {
                        // ── General Section ──
                        generalPreferencesSection(
                            currentUser = currentUser,
                            onLanguageClick = { showLanguageDialog = true },
                            onTimeFormatClick = { showTimeFormatDialog = true },
                            onWeekendDaysClick = { showWeekendDaysDialog = true },
                            searchQuery = searchQuery,
                            showHeader = true
                        )

                        // ── Appearance Section ──
                        appearancePreferencesSection(
                            currentUser = currentUser,
                            onThemeClick = { showThemeDialog = true },
                            onNotificationIconClick = { showNotificationIconDialog = true },
                            onTimelineModeChange = { isChecked ->
                                userViewModel.updateCurrentUser { it.copy(timelineModeEnabled = isChecked) }
                            },
                            onThickerCalendarChange = { isChecked ->
                                userViewModel.updateCurrentUser { it.copy(thickerCalendarDayHighlight = isChecked) }
                            },
                            onHideAddNavButtonChange = { isChecked ->
                                userViewModel.updateCurrentUser { it.copy(hideAddMedicineNavButton = isChecked) }
                            },
                            onSlotRollupChange = { isChecked ->
                                userViewModel.updateCurrentUser { it.copy(slotRollupEnabled = isChecked) }
                            },
                            searchQuery = searchQuery,
                            showHeader = true
                        )

                        // ── Notifications & Alarms Section ──
                        notificationAlarmPreferencesSection(
                            currentUser = currentUser,
                            onReminderTypeClick = { showReminderTypeDialog = true },
                            onSlideActionsChange = { isChecked ->
                                userViewModel.updateCurrentUser { it.copy(slideActionsEnabled = isChecked) }
                            },
                            onLockscreenDetailsChange = { isChecked ->
                                userViewModel.updateCurrentUser { it.copy(lockscreenDetailsEnabled = isChecked) }
                                // Guard: Use non-blocking apply() on UI thread instead of synchronous disk commit() to prevent frame drops
                                context.getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
                                    .edit()
                                    .putBoolean("lockscreen_details_enabled", isChecked)
                                    .apply()
                            },
                            onCustomSnoozePopupChange = { isChecked ->
                                userViewModel.updateCurrentUser { it.copy(customSnoozePopupEnabled = isChecked) }
                            },
                            onAlarmSoundClick = { showAlarmSoundDialog = true },
                            onAlarmDurationClick = { showAlarmDurationDialog = true },
                            onSnoozeClick = { showSnoozeDialog = true },
                            onNaggingEnabledChange = { isChecked ->
                                userViewModel.updateCurrentUser { it.copy(naggingRemindersEnabled = isChecked) }
                            },
                            onNaggingIntervalClick = { showNaggingIntervalDialog = true },
                            onNaggingRepeatsClick = { showNaggingRepeatsDialog = true },
                            searchQuery = searchQuery,
                            showHeader = true
                        )

                        // ── Dose Tracking Section ──
                        doseTrackingPreferencesSection(
                            currentUser = currentUser,
                            onAllowDoseSkippingChange = { isChecked ->
                                userViewModel.updateCurrentUser { it.copy(allowDoseSkipping = isChecked) }
                            },
                            onAllowCustomDoseTimeChange = { isChecked ->
                                userViewModel.updateCurrentUser { it.copy(allowCustomDoseTime = isChecked) }
                            },
                            onAllowDoseAdjustmentChange = { isChecked ->
                                userViewModel.updateCurrentUser { it.copy(allowDoseAdjustment = isChecked) }
                            },
                            onAllowDoseUndoChange = { isChecked ->
                                userViewModel.updateCurrentUser { it.copy(allowDoseUndo = isChecked) }
                            },
                            onAllowDoseNotesChange = { isChecked ->
                                userViewModel.updateCurrentUser { user ->
                                    if (!isChecked) {
                                        user.copy(allowDoseNotes = false, promptDoseNotes = false)
                                    } else {
                                        user.copy(allowDoseNotes = true)
                                    }
                                }
                            },
                            onPromptDoseNotesChange = { isChecked ->
                                userViewModel.updateCurrentUser { it.copy(promptDoseNotes = isChecked) }
                            },
                            onIntakeSafeguardChange = { isChecked ->
                                userViewModel.updateCurrentUser { it.copy(intakeSafeguardEnabled = isChecked) }
                                if (!isChecked) {
                                    com.example.dosezy.notifications.IntakeSafeguardManager.cancelCountdown(context)
                                }
                            },
                            onIntakeDurationClick = { showIntakeDurationDialog = true },
                            onLateAfterClick = { showLateAfterDialog = true },
                            onMissedAfterClick = { showMissedAfterDialog = true },
                            searchQuery = searchQuery,
                            showHeader = true
                        )
                    }

                    item {
                        Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
                        Spacer(modifier = Modifier.height(32.dp))
                    }
                }
            } else {
                // When not searching: Zoom navigation between 2x2 squircle grid and section details (#154)
                AnimatedContent(
                    targetState = selectedSection,
                    transitionSpec = {
                        if (targetState != null) {
                            (fadeIn(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) +
                             scaleIn(initialScale = 0.88f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)))
                                .togetherWith(fadeOut() + scaleOut(targetScale = 1.08f))
                        } else {
                            (fadeIn(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) +
                             scaleIn(initialScale = 1.08f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)))
                                .togetherWith(fadeOut() + scaleOut(targetScale = 0.88f))
                        }
                    },
                    label = "preferences_section_zoom",
                    modifier = Modifier.fillMaxSize()
                ) { activeSection ->
                    when (activeSection) {
                        null -> {
                            // 2-column square squircle buttons with large icon and title each (#154)
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(IntrinsicSize.Max),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    PreferenceSectionCard(
                                        section = PreferenceSection.GENERAL,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(),
                                        onClick = { selectedSection = PreferenceSection.GENERAL }
                                    )
                                    PreferenceSectionCard(
                                        section = PreferenceSection.APPEARANCE,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(),
                                        onClick = { selectedSection = PreferenceSection.APPEARANCE }
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(IntrinsicSize.Max),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    PreferenceSectionCard(
                                        section = PreferenceSection.NOTIFICATIONS,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(),
                                        onClick = { selectedSection = PreferenceSection.NOTIFICATIONS }
                                    )
                                    PreferenceSectionCard(
                                        section = PreferenceSection.DOSE_TRACKING,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(),
                                        onClick = { selectedSection = PreferenceSection.DOSE_TRACKING }
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    ResetPreferencesCard(
                                        section = null,
                                        enabled = currentUser?.hasModifiedPreferences(null) == true,
                                        onClick = {
                                            resetTargetSection = null
                                            showResetDialog = true
                                        }
                                    )
                                }
                                Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
                                Spacer(modifier = Modifier.height(32.dp))
                            }
                        }
                        PreferenceSection.GENERAL -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(top = 6.dp)
                            ) {
                                generalPreferencesSection(
                                    currentUser = currentUser,
                                    onLanguageClick = { showLanguageDialog = true },
                                    onTimeFormatClick = { showTimeFormatDialog = true },
                                    onWeekendDaysClick = { showWeekendDaysDialog = true },
                                    showHeader = false
                                )
                                preferenceSectionResetFooter(
                                    section = activeSection,
                                    enabled = currentUser?.hasModifiedPreferences(activeSection) == true,
                                    onClick = {
                                        resetTargetSection = activeSection
                                        showResetDialog = true
                                    }
                                )
                            }
                        }
                        PreferenceSection.APPEARANCE -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(top = 6.dp)
                            ) {
                                appearancePreferencesSection(
                                    currentUser = currentUser,
                                    onThemeClick = { showThemeDialog = true },
                                    onNotificationIconClick = { showNotificationIconDialog = true },
                                    onTimelineModeChange = { isChecked ->
                                        userViewModel.updateCurrentUser { it.copy(timelineModeEnabled = isChecked) }
                                    },
                                    onThickerCalendarChange = { isChecked ->
                                        userViewModel.updateCurrentUser { it.copy(thickerCalendarDayHighlight = isChecked) }
                                    },
                                    onHideAddNavButtonChange = { isChecked ->
                                        userViewModel.updateCurrentUser { it.copy(hideAddMedicineNavButton = isChecked) }
                                    },
                                    onSlotRollupChange = { isChecked ->
                                        userViewModel.updateCurrentUser { it.copy(slotRollupEnabled = isChecked) }
                                    },
                                    showHeader = false
                                )
                                preferenceSectionResetFooter(
                                    section = activeSection,
                                    enabled = currentUser?.hasModifiedPreferences(activeSection) == true,
                                    onClick = {
                                        resetTargetSection = activeSection
                                        showResetDialog = true
                                    }
                                )
                            }
                        }
                        PreferenceSection.NOTIFICATIONS -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(top = 6.dp)
                            ) {
                                notificationAlarmPreferencesSection(
                                    currentUser = currentUser,
                                    onReminderTypeClick = { showReminderTypeDialog = true },
                                    onSlideActionsChange = { isChecked ->
                                        userViewModel.updateCurrentUser { it.copy(slideActionsEnabled = isChecked) }
                                    },
                                    onLockscreenDetailsChange = { isChecked ->
                                        userViewModel.updateCurrentUser { it.copy(lockscreenDetailsEnabled = isChecked) }
                                        // Guard: Use non-blocking apply() on UI thread instead of synchronous disk commit() to prevent frame drops
                                        context.getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
                                            .edit()
                                            .putBoolean("lockscreen_details_enabled", isChecked)
                                            .apply()
                                    },
                                    onCustomSnoozePopupChange = { isChecked ->
                                        userViewModel.updateCurrentUser { it.copy(customSnoozePopupEnabled = isChecked) }
                                    },
                                    onAlarmSoundClick = { showAlarmSoundDialog = true },
                                    onAlarmDurationClick = { showAlarmDurationDialog = true },
                                    onSnoozeClick = { showSnoozeDialog = true },
                                    onNaggingEnabledChange = { isChecked ->
                                        userViewModel.updateCurrentUser { it.copy(naggingRemindersEnabled = isChecked) }
                                    },
                                    onNaggingIntervalClick = { showNaggingIntervalDialog = true },
                                    onNaggingRepeatsClick = { showNaggingRepeatsDialog = true },
                                    showHeader = false
                                )
                                preferenceSectionResetFooter(
                                    section = activeSection,
                                    enabled = currentUser?.hasModifiedPreferences(activeSection) == true,
                                    onClick = {
                                        resetTargetSection = activeSection
                                        showResetDialog = true
                                    }
                                )
                            }
                        }
                        PreferenceSection.DOSE_TRACKING -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(top = 6.dp)
                            ) {
                                doseTrackingPreferencesSection(
                                    currentUser = currentUser,
                                    onAllowDoseSkippingChange = { isChecked ->
                                        userViewModel.updateCurrentUser { it.copy(allowDoseSkipping = isChecked) }
                                    },
                                    onAllowCustomDoseTimeChange = { isChecked ->
                                        userViewModel.updateCurrentUser { it.copy(allowCustomDoseTime = isChecked) }
                                    },
                                    onAllowDoseAdjustmentChange = { isChecked ->
                                        userViewModel.updateCurrentUser { it.copy(allowDoseAdjustment = isChecked) }
                                    },
                                    onAllowDoseUndoChange = { isChecked ->
                                        userViewModel.updateCurrentUser { it.copy(allowDoseUndo = isChecked) }
                                    },
                                    onAllowDoseNotesChange = { isChecked ->
                                        userViewModel.updateCurrentUser { user ->
                                            if (!isChecked) {
                                                user.copy(allowDoseNotes = false, promptDoseNotes = false)
                                            } else {
                                                user.copy(allowDoseNotes = true)
                                            }
                                        }
                                    },
                                    onPromptDoseNotesChange = { isChecked ->
                                        userViewModel.updateCurrentUser { it.copy(promptDoseNotes = isChecked) }
                                    },
                                    onIntakeSafeguardChange = { isChecked ->
                                        userViewModel.updateCurrentUser { it.copy(intakeSafeguardEnabled = isChecked) }
                                        if (!isChecked) {
                                            com.example.dosezy.notifications.IntakeSafeguardManager.cancelCountdown(context)
                                        }
                                    },
                                    onIntakeDurationClick = { showIntakeDurationDialog = true },
                                    onLateAfterClick = { showLateAfterDialog = true },
                                    onMissedAfterClick = { showMissedAfterDialog = true },
                                    showHeader = false
                                )
                                preferenceSectionResetFooter(
                                    section = activeSection,
                                    enabled = currentUser?.hasModifiedPreferences(activeSection) == true,
                                    onClick = {
                                        resetTargetSection = activeSection
                                        showResetDialog = true
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Nagging Interval Dialog
        if (showNaggingIntervalDialog) {
            val options = listOf(5, 10, 15, 20, 30).map { mins ->
                stringResource(R.string.minutes_format, mins) to mins
            }
            com.example.dosezy.ui.components.SelectionDialog(
                title = stringResource(R.string.pref_nagging_interval),
                options = options,
                currentSelection = currentUser?.naggingIntervalMinutes ?: 5,
                onOptionSelected = { mins ->
                    userViewModel.updateCurrentUser { it.copy(naggingIntervalMinutes = mins) }
                    showNaggingIntervalDialog = false
                },
                onDismiss = { showNaggingIntervalDialog = false }
            )
        }

        // Nagging Repeats Dialog (#119)
        if (showNaggingRepeatsDialog) {
            val options = listOf(
                stringResource(R.string.pref_nagging_repeats_continuous) to 0,
                stringResource(R.string.pref_nagging_repeats_format, 1) to 1,
                stringResource(R.string.pref_nagging_repeats_format, 2) to 2,
                stringResource(R.string.pref_nagging_repeats_format, 3) to 3,
                stringResource(R.string.pref_nagging_repeats_format, 5) to 5,
                stringResource(R.string.pref_nagging_repeats_format, 10) to 10
            )
            com.example.dosezy.ui.components.SelectionDialog(
                title = stringResource(R.string.pref_nagging_max_repeats),
                options = options,
                currentSelection = currentUser?.naggingMaxRepeats ?: 3,
                onOptionSelected = { count ->
                    userViewModel.updateCurrentUser { it.copy(naggingMaxRepeats = count) }
                    showNaggingRepeatsDialog = false
                },
                onDismiss = { showNaggingRepeatsDialog = false }
            )
        }

        // Theme Selection Dialog
        if (showThemeDialog) {
            ThemeSelectionDialog(
                currentTheme = currentUser?.theme ?: Theme.SYSTEM,
                onThemeSelected = { newTheme ->
                    userViewModel.updateCurrentUser { it.copy(theme = newTheme) }
                    showThemeDialog = false
                },
                onDismiss = { showThemeDialog = false }
            )
        }

        // Notification Icon Style Selection Dialog (#184)
        if (showNotificationIconDialog) {
            NotificationIconStyleSelectionDialog(
                currentStyle = currentUser?.notificationIconStyle ?: NotificationIconStyle.DEFAULT,
                onStyleSelected = { newStyle ->
                    userViewModel.updateCurrentUser { it.copy(notificationIconStyle = newStyle) }
                    showNotificationIconDialog = false
                },
                onDismiss = { showNotificationIconDialog = false }
            )
        }

        // Time Format Selection Dialog
        if (showTimeFormatDialog) {
            TimeFormatSelectionDialog(
                currentTimeFormat = currentUser?.timeFormat ?: TimeFormat.SYSTEM,
                onTimeFormatSelected = { newTimeFormat ->
                    userViewModel.updateCurrentUser { it.copy(timeFormat = newTimeFormat) }
                    showTimeFormatDialog = false
                },
                onDismiss = { showTimeFormatDialog = false }
            )
        }

        // Late After Selection Dialog (#119)
        if (showLateAfterDialog) {
            LateAfterSelectionDialog(
                currentMinutes = currentUser?.lateAfterMinutes ?: 180,
                currentMissedMinutes = currentUser?.missedAfterMinutes ?: 360,
                onMinutesSelected = { newMinutes ->
                    userViewModel.updateCurrentUser { user ->
                        val missedOptions = listOf(30, 45, 60, 90, 120, 180, 240, 360, 480, 720)
                        val safeMissed = if (user.missedAfterMinutes <= newMinutes) {
                            missedOptions.firstOrNull { it > newMinutes } ?: (newMinutes + 60)
                        } else {
                            user.missedAfterMinutes
                        }
                        user.copy(considerLateAfter = newMinutes, considerMissedAfter = safeMissed)
                    }
                    showLateAfterDialog = false
                },
                onDismiss = { showLateAfterDialog = false }
            )
        }

        // Missed After Selection Dialog (#119)
        if (showMissedAfterDialog) {
            MissedAfterSelectionDialog(
                currentMinutes = currentUser?.missedAfterMinutes ?: 360,
                currentLateMinutes = currentUser?.lateAfterMinutes ?: 180,
                onMinutesSelected = { newMinutes ->
                    userViewModel.updateCurrentUser { user ->
                        val lateOptions = listOf(15, 30, 45, 60, 90, 120, 180, 240)
                        val safeLate = if (user.lateAfterMinutes >= newMinutes) {
                            lateOptions.lastOrNull { it < newMinutes } ?: (newMinutes - 15).coerceAtLeast(15)
                        } else {
                            user.lateAfterMinutes
                        }
                        user.copy(considerMissedAfter = newMinutes, considerLateAfter = safeLate)
                    }
                    showMissedAfterDialog = false
                },
                onDismiss = { showMissedAfterDialog = false }
            )
        }

        // Language Selection Dialog
        if (showLanguageDialog) {
            LanguageSelectionDialog(
                currentLanguage = currentUser?.language ?: Language.SYSTEM,
                onLanguageSelected = { newLanguage ->
                    showLanguageDialog = false
                    if (currentUser != null) {
                        // Guard: MainActivity's reactive LaunchedEffect(currentUser?.language) applies locale & recreation once when language changes
                        userViewModel.updateCurrentUser { it.copy(language = newLanguage) }
                    }
                },
                onDismiss = { showLanguageDialog = false }
            )
        }

        // Weekend Days Selection Dialog (#191)
        if (showWeekendDaysDialog) {
            val userLocale = LocaleHelper.getLocale(currentUser?.language ?: Language.SYSTEM, context)
            val sysResolvedLabel = when (com.example.dosezy.utils.TimeFormatUtils.resolveWeekendDaysOption(WeekendDays.SYSTEM, userLocale)) {
                WeekendDays.FRI_SAT -> stringResource(R.string.weekend_days_fri_sat_short)
                else -> stringResource(R.string.weekend_days_sat_sun_short)
            }
            WeekendDaysSelectionDialog(
                currentWeekendDays = currentUser?.weekendDays ?: WeekendDays.SYSTEM,
                systemResolvedLabel = sysResolvedLabel,
                onWeekendDaysSelected = { newWeekendDays ->
                    userViewModel.updateCurrentUser { it.copy(weekendDays = newWeekendDays) }
                    showWeekendDaysDialog = false
                },
                onDismiss = { showWeekendDaysDialog = false }
            )
        }

        // Snooze Selection Dialog
        if (showSnoozeDialog) {
            SnoozeSelectionDialog(
                currentMinutes = currentUser?.snoozeDuration ?: 10,
                onMinutesSelected = { newMinutes ->
                    userViewModel.updateCurrentUser { it.copy(snoozeDuration = newMinutes) }
                    showSnoozeDialog = false
                },
                onDismiss = { showSnoozeDialog = false }
            )
        }

        // Alarm Sound Selection Dialog
        if (showAlarmSoundDialog) {
            AlarmSoundSelectionDialog(
                currentSound = currentUser?.alarmSound ?: AlarmSound.SYSTEM_DEFAULT,
                customSoundTitle = currentUser?.customAlarmSoundTitle,
                customSoundPath = currentUser?.customAlarmSoundPath,
                onSoundSelected = { newSound, customPath, customTitle ->
                    val oldCustomPath = currentUser?.customAlarmSoundPath
                    userViewModel.updateCurrentUser(
                        onComplete = {
                            // Guard: Delete superseded custom audio on IO only after Room update commits
                            if (newSound == AlarmSound.CUSTOM && customPath != null && customPath != oldCustomPath) {
                                kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                                    com.example.dosezy.utils.SoundUtils.deleteCustomAudio(context, oldCustomPath)
                                }
                            }
                        }
                    ) { user ->
                        user.copy(
                            alarmSound = newSound,
                            customAlarmSoundPath = if (newSound == AlarmSound.CUSTOM) (customPath ?: user.customAlarmSoundPath) else user.customAlarmSoundPath,
                            customAlarmSoundTitle = if (newSound == AlarmSound.CUSTOM) (customTitle ?: user.customAlarmSoundTitle) else user.customAlarmSoundTitle
                        )
                    }
                },
                onDismiss = { showAlarmSoundDialog = false }
            )
        }

        // Alarm Duration Selection Dialog
        if (showAlarmDurationDialog) {
            AlarmDurationSelectionDialog(
                currentDuration = currentUser?.alarmDurationSeconds ?: 0,
                onDurationSelected = { newDuration ->
                    userViewModel.updateCurrentUser { it.copy(alarmDurationSeconds = newDuration) }
                    showAlarmDurationDialog = false
                },
                onDismiss = { showAlarmDurationDialog = false }
            )
        }

        // Guard: ADHD support intake countdown duration selection dialog (#104)
        if (showIntakeDurationDialog) {
            IntakeDurationSelectionDialog(
                currentSeconds = currentUser?.intakeCountdownSeconds ?: 120,
                onDurationSelected = { newSeconds ->
                    userViewModel.updateCurrentUser { it.copy(intakeCountdownSeconds = newSeconds) }
                    showIntakeDurationDialog = false
                },
                onDismiss = { showIntakeDurationDialog = false }
            )
        }

        // Guard: Reminder style selection dialog (Alarm vs Notification) (#111)
        if (showReminderTypeDialog) {
            ReminderTypeSelectionDialog(
                currentReminderType = currentUser?.reminderType ?: com.example.dosezy.data.model.ReminderType.ALARM,
                onReminderTypeSelected = { newType: com.example.dosezy.data.model.ReminderType ->
                    userViewModel.updateCurrentUser { it.copy(reminderType = newType) }
                    showReminderTypeDialog = false
                },
                onDismiss = { showReminderTypeDialog = false }
            )
        }

        // Reset Preferences Confirmation Dialog (#170)
        if (showResetDialog) {
            ResetPreferencesConfirmationDialog(
                section = resetTargetSection,
                onConfirm = {
                    val target = resetTargetSection
                    showResetDialog = false
                    performPreferencesReset(target)
                },
                onDismiss = { showResetDialog = false }
            )
        }
    }
}

/**
 * Checks whether any preference item matches the given search query string (#154).
 */
@Composable
private fun hasAnyPreferenceMatches(
    query: String,
    currentUser: User?
): Boolean {
    val q = query.trim()
    if (q.isEmpty()) return true

    val context = LocalContext.current
    val sysLangName = LocaleHelper.getSystemLanguageDisplayName(context)

    // General
    val langTitle = stringResource(R.string.pref_language)
    val langVal = currentUser?.language?.let {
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
    if (langTitle.contains(q, ignoreCase = true) || langVal.contains(q, ignoreCase = true)) return true
    val sysTimeFormatName = if (com.example.dosezy.utils.TimeFormatUtils.is24Hour(TimeFormat.SYSTEM, context)) {
        stringResource(R.string.time_format_24)
    } else {
        stringResource(R.string.time_format_12)
    }
    val timeFormatLabel = when (currentUser?.timeFormat ?: TimeFormat.SYSTEM) {
        TimeFormat.SYSTEM -> "${stringResource(R.string.system_default)} ($sysTimeFormatName)"
        TimeFormat.HOUR_12 -> stringResource(R.string.time_format_12)
        TimeFormat.HOUR_24 -> stringResource(R.string.time_format_24)
    }
    if (stringResource(R.string.pref_time_format).contains(q, ignoreCase = true) || timeFormatLabel.contains(q, ignoreCase = true)) return true
    val userLocaleForSearch = LocaleHelper.getLocale(currentUser?.language ?: Language.SYSTEM, context)
    val sysWeekendShort = when (com.example.dosezy.utils.TimeFormatUtils.resolveWeekendDaysOption(WeekendDays.SYSTEM, userLocaleForSearch)) {
        WeekendDays.FRI_SAT -> stringResource(R.string.weekend_days_fri_sat_short)
        else -> stringResource(R.string.weekend_days_sat_sun_short)
    }
    val weekendLabel = when (currentUser?.weekendDays ?: WeekendDays.SYSTEM) {
        WeekendDays.SYSTEM -> "${stringResource(R.string.system_default)} ($sysWeekendShort)"
        WeekendDays.SAT_SUN -> stringResource(R.string.weekend_days_sat_sun)
        WeekendDays.FRI_SAT -> stringResource(R.string.weekend_days_fri_sat)
    }
    if (stringResource(R.string.pref_weekend_days).contains(q, ignoreCase = true) || weekendLabel.contains(q, ignoreCase = true)) return true

    // Appearance
    val themeTitle = stringResource(R.string.pref_theme)
    val themeVal = when (currentUser?.theme ?: Theme.SYSTEM) {
        Theme.SYSTEM -> stringResource(R.string.theme_system)
        Theme.LIGHT -> stringResource(R.string.theme_light)
        Theme.DARK -> stringResource(R.string.theme_dark)
    }
    if (themeTitle.contains(q, ignoreCase = true) || themeVal.contains(q, ignoreCase = true)) return true
    val notifIconTitle = stringResource(R.string.pref_notification_icon_style_title)
    val notifIconVal = when (currentUser?.notificationIconStyle ?: NotificationIconStyle.DEFAULT) {
        NotificationIconStyle.DEFAULT -> stringResource(R.string.notif_icon_style_default)
        NotificationIconStyle.MONOCHROME_WHITE -> stringResource(R.string.notif_icon_style_white)
        NotificationIconStyle.MONOCHROME_BLACK -> stringResource(R.string.notif_icon_style_black)
    }
    if (notifIconTitle.contains(q, ignoreCase = true) || notifIconVal.contains(q, ignoreCase = true)) return true
    if (stringResource(R.string.pref_timeline_mode_title).contains(q, ignoreCase = true) || stringResource(R.string.pref_timeline_mode_desc).contains(q, ignoreCase = true)) return true
    if (stringResource(R.string.pref_calendar_thicker_highlight_title).contains(q, ignoreCase = true) || stringResource(R.string.pref_calendar_thicker_highlight_desc).contains(q, ignoreCase = true)) return true
    if (stringResource(R.string.pref_hide_add_nav_button_title).contains(q, ignoreCase = true) || stringResource(R.string.pref_hide_add_nav_button_desc).contains(q, ignoreCase = true)) return true
    if (stringResource(R.string.pref_slot_rollup_title).contains(q, ignoreCase = true) || stringResource(R.string.pref_slot_rollup_desc).contains(q, ignoreCase = true)) return true

    // Notifications
    val currentReminderType = currentUser?.reminderType ?: com.example.dosezy.data.model.ReminderType.ALARM
    if (stringResource(R.string.pref_reminder_type_title).contains(q, ignoreCase = true) || stringResource(currentReminderType.titleRes).contains(q, ignoreCase = true)) return true
    if (stringResource(R.string.pref_slide_actions_title).contains(q, ignoreCase = true) || stringResource(R.string.pref_slide_actions_desc).contains(q, ignoreCase = true)) return true
    if (stringResource(R.string.pref_lockscreen_details_title).contains(q, ignoreCase = true) || stringResource(R.string.pref_lockscreen_details_desc).contains(q, ignoreCase = true)) return true
    val soundTitle = stringResource(R.string.pref_alarm_sound)
    val currentSound = currentUser?.alarmSound ?: AlarmSound.SYSTEM_DEFAULT
    val customTitle = currentUser?.customAlarmSoundTitle
    val soundDisplayValue = if (currentSound == AlarmSound.CUSTOM && !customTitle.isNullOrBlank()) customTitle else stringResource(currentSound.getTitleRes())
    if (soundTitle.contains(q, ignoreCase = true) || soundDisplayValue.contains(q, ignoreCase = true)) return true
    val currentDuration = currentUser?.alarmDurationSeconds ?: 0
    val durationText = when (currentDuration) {
        -1 -> stringResource(R.string.alarm_duration_once)
        15 -> stringResource(R.string.alarm_duration_15s)
        30 -> stringResource(R.string.alarm_duration_30s)
        60 -> stringResource(R.string.alarm_duration_1m)
        120 -> stringResource(R.string.alarm_duration_2m)
        300 -> stringResource(R.string.alarm_duration_5m)
        else -> stringResource(R.string.alarm_duration_continuous)
    }
    if (stringResource(R.string.pref_alarm_duration_title).contains(q, ignoreCase = true) || durationText.contains(q, ignoreCase = true)) return true
    val snoozeVal = stringResource(R.string.minutes_format, currentUser?.snoozeDuration ?: 10)
    if (stringResource(R.string.pref_snooze_duration).contains(q, ignoreCase = true) || snoozeVal.contains(q, ignoreCase = true)) return true
    if (stringResource(R.string.pref_custom_snooze_title).contains(q, ignoreCase = true) || stringResource(R.string.pref_custom_snooze_desc).contains(q, ignoreCase = true)) return true
    if (stringResource(R.string.pref_nagging_title).contains(q, ignoreCase = true) || stringResource(R.string.pref_nagging_desc).contains(q, ignoreCase = true) || stringResource(R.string.pref_nagging_interval).contains(q, ignoreCase = true) || stringResource(R.string.pref_nagging_max_repeats).contains(q, ignoreCase = true)) return true

    // Dose Tracking
    if (stringResource(R.string.pref_allow_skip_title).contains(q, ignoreCase = true) || stringResource(R.string.pref_allow_skip_desc).contains(q, ignoreCase = true)) return true
    if (stringResource(R.string.pref_manually_record_dose_time_title).contains(q, ignoreCase = true) || stringResource(R.string.pref_manually_record_dose_time_desc).contains(q, ignoreCase = true)) return true
    if (stringResource(R.string.pref_allow_dose_adjustment_title).contains(q, ignoreCase = true) || stringResource(R.string.pref_allow_dose_adjustment_desc).contains(q, ignoreCase = true)) return true
    if (stringResource(R.string.pref_allow_undo_title).contains(q, ignoreCase = true) || stringResource(R.string.pref_allow_undo_desc).contains(q, ignoreCase = true)) return true
    if (stringResource(R.string.pref_allow_dose_notes_title).contains(q, ignoreCase = true) || stringResource(R.string.pref_allow_dose_notes_desc).contains(q, ignoreCase = true) || stringResource(R.string.pref_prompt_dose_notes_title).contains(q, ignoreCase = true) || stringResource(R.string.pref_prompt_dose_notes_desc).contains(q, ignoreCase = true)) return true
    if (stringResource(R.string.pref_intake_safeguard_title).contains(q, ignoreCase = true) || stringResource(R.string.pref_intake_safeguard_desc).contains(q, ignoreCase = true) || stringResource(R.string.pref_intake_duration_title).contains(q, ignoreCase = true)) return true
    val lateMins = currentUser?.lateAfterMinutes ?: 180
    val lateLabel = if (lateMins < 60 || lateMins % 60 != 0) {
        stringResource(R.string.minutes_format, lateMins)
    } else {
        val hours = lateMins / 60
        if (hours == 1) stringResource(R.string.hour_format, hours) else stringResource(R.string.hours_format, hours)
    }
    if (stringResource(R.string.pref_late_after).contains(q, ignoreCase = true) || lateLabel.contains(q, ignoreCase = true)) return true
    val missedMins = currentUser?.missedAfterMinutes ?: 360
    val missedLabel = if (missedMins < 60 || missedMins % 60 != 0) {
        stringResource(R.string.minutes_format, missedMins)
    } else {
        val hours = missedMins / 60
        if (hours == 1) stringResource(R.string.hour_format, hours) else stringResource(R.string.hours_format, hours)
    }
    if (stringResource(R.string.pref_missed_after).contains(q, ignoreCase = true) || missedLabel.contains(q, ignoreCase = true)) return true

    return false
}
