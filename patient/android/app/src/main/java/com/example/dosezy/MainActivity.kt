/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.createGraph
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import com.example.dosezy.ui.components.CustomNavigationBar
import com.example.dosezy.ui.components.navigateSafely
import com.example.dosezy.ui.screens.DebugScreen
import com.example.dosezy.ui.screens.HomeScreen
import com.example.dosezy.ui.screens.LoadingScreen
import com.example.dosezy.ui.screens.MedicinesScreen
import com.example.dosezy.ui.screens.MenuScreen
import com.example.dosezy.ui.screens.NewUserScreen
import com.example.dosezy.ui.screens.ScheduleScreen
import com.example.dosezy.ui.subscreens.AboutScreen
import com.example.dosezy.ui.subscreens.AddMedScreen
import com.example.dosezy.ui.subscreens.EditMedScreen
import com.example.dosezy.ui.subscreens.AnalyticsScreen
import com.example.dosezy.ui.subscreens.MedicineHistoryScreen
import com.example.dosezy.ui.subscreens.BackupRestoreScreen
import com.example.dosezy.ui.subscreens.CaregiverSharingScreen
import com.example.dosezy.ui.subscreens.CloudSetupScreen
import com.example.dosezy.ui.subscreens.EmergencyScreen
import com.example.dosezy.ui.subscreens.FaqScreen
import com.example.dosezy.ui.subscreens.HelpSupportScreen
import com.example.dosezy.ui.subscreens.ManageProfileScreen
import com.example.dosezy.ui.subscreens.PharmacyOrderScreen
import com.example.dosezy.ui.subscreens.PreferencesScreen
import com.example.dosezy.ui.subscreens.SwitchProfileScreen
import com.example.dosezy.ui.components.AppPromptCoordinator
import androidx.compose.foundation.isSystemInDarkTheme
import com.example.dosezy.data.model.Theme
import com.example.dosezy.notifications.AlarmActivity
import com.example.dosezy.notifications.AlarmAudioPlayer
import com.example.dosezy.ui.theme.DosezyTheme
import com.example.dosezy.utils.ReviewPreferences
import com.example.dosezy.ui.viewmodels.UserViewModel
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val userViewModel: UserViewModel by viewModels()


    override fun applyOverrideConfiguration(overrideConfiguration: android.content.res.Configuration?) {
        if (overrideConfiguration != null) {
            val savedLanguage = com.example.dosezy.utils.LocaleHelper.getSavedLanguage(this)
            // Guard: Only override configuration if user explicitly set a non-system language; let system-provided configuration pass through cleanly for Language.SYSTEM (#151)
            if (savedLanguage != com.example.dosezy.data.model.Language.SYSTEM) {
                val targetLocale = com.example.dosezy.utils.LocaleHelper.getLocale(savedLanguage, this)
                overrideConfiguration.setLocale(targetLocale)
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                    overrideConfiguration.setLocales(android.os.LocaleList(targetLocale))
                }
                overrideConfiguration.setLayoutDirection(targetLocale)
            }
        }
        super.applyOverrideConfiguration(overrideConfiguration)
    }

    private val pendingRouteState = androidx.compose.runtime.mutableStateOf<String?>(null)
    private val pendingTargetEntryIdState = androidx.compose.runtime.mutableStateOf<String?>(null)
    private val pendingTargetTimeState = androidx.compose.runtime.mutableStateOf<String?>(null)
    private val pendingTargetUserIdState = androidx.compose.runtime.mutableStateOf<String?>(null)

    private fun consumeLaunchIntentExtras(targetIntent: android.content.Intent, isNewIntent: Boolean) {
        // Guard: Stop ringing alarm sound and vibration if launched from notification tap or while alarm is playing (#BUG-ALARM-TAP-STOP)
        if (targetIntent.getBooleanExtra("from_alarm", false) || AlarmAudioPlayer.isPlaying()) {
            AlarmActivity.stopActiveAlarm()
        }
        val targetUserId = targetIntent.getStringExtra("switch_to_user_id")
        val switchedProfile = !targetUserId.isNullOrBlank()
        if (switchedProfile) {
            pendingTargetUserIdState.value = targetUserId
            // Guard: Clear stale deep-link target state only if pendingTargetUserIdState still belongs to this missing user
            userViewModel.setCurrentUserById(targetUserId!!) {
                if (pendingTargetUserIdState.value == targetUserId) {
                    pendingTargetUserIdState.value = null
                    pendingTargetEntryIdState.value = null
                    pendingTargetTimeState.value = null
                }
            }
        } else {
            pendingTargetUserIdState.value = null
        }
        val targetEntryId = targetIntent.getStringExtra("target_entry_id")
        val targetTime = targetIntent.getStringExtra("target_time")
        if (!targetEntryId.isNullOrBlank()) {
            pendingTargetEntryIdState.value = targetEntryId
        }
        if (!targetTime.isNullOrBlank()) {
            pendingTargetTimeState.value = targetTime
        }
        val targetFragment = targetIntent.getStringExtra("fragment")
        if (targetFragment in listOf("home", "schedule", "medicines")) {
            pendingRouteState.value = targetFragment
        } else if (isNewIntent && switchedProfile) {
            pendingRouteState.value = "home"
        }
        // Guard: Clear consumed notification/widget extras so dark-mode, locale, or font-scale recreation never replays them
        targetIntent.removeExtra("from_alarm")
        targetIntent.removeExtra("switch_to_user_id")
        targetIntent.removeExtra("target_entry_id")
        targetIntent.removeExtra("target_time")
        targetIntent.removeExtra("fragment")
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeLaunchIntentExtras(intent, isNewIntent = true)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // Guard: Preserve unconsumed notification/widget deep-link extras across Activity recreation (e.g. API 33+ per-profile language switch)
        pendingRouteState.value?.let { outState.putString("pending_route", it) }
        pendingTargetEntryIdState.value?.let { outState.putString("pending_target_entry_id", it) }
        pendingTargetTimeState.value?.let { outState.putString("pending_target_time", it) }
        pendingTargetUserIdState.value?.let { outState.putString("pending_target_user_id", it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val launchPrefs = getSharedPreferences("app_prefs", MODE_PRIVATE)
        val systemInDarkOnLaunch = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val isDarkOnLaunch = when (launchPrefs.getString("theme", "system")) {
            "dark" -> true
            "light" -> false
            else -> systemInDarkOnLaunch
        }
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ) { isDarkOnLaunch },
            navigationBarStyle = if (isDarkOnLaunch) {
                androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            } else {
                androidx.activity.SystemBarStyle.light(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.argb(0x80, 0x1b, 0x1b, 0x1b)
                )
            }
        )
        super.onCreate(savedInstanceState)
        // Guard: Do not programmatically lock portrait orientation so tablets, foldables, and desktop displays resize cleanly (#120)

        // Guard: Record initial install epoch timestamp on cold start to gate review prompt eligibility (#146)
        ReviewPreferences.recordAppLaunch(applicationContext)

        if (savedInstanceState == null) {
            consumeLaunchIntentExtras(intent, isNewIntent = false)
        } else {
            pendingRouteState.value = savedInstanceState.getString("pending_route")
            pendingTargetEntryIdState.value = savedInstanceState.getString("pending_target_entry_id")
            pendingTargetTimeState.value = savedInstanceState.getString("pending_target_time")
            pendingTargetUserIdState.value = savedInstanceState.getString("pending_target_user_id")
        }

        // Safety fallback: if an uncaught locale/formatting error occurs, reset language to SYSTEM so app opens cleanly on next launch
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val isLocaleOrFormatError = throwable is java.util.MissingFormatArgumentException ||
                    throwable is java.util.UnknownFormatConversionException ||
                    throwable is android.content.res.Resources.NotFoundException ||
                    throwable.cause is java.util.MissingFormatArgumentException ||
                    throwable.cause is java.util.UnknownFormatConversionException

            if (isLocaleOrFormatError) {
                try {
                    // Guard: Use synchronous commit() and reset Android 13+ LocaleManager before process crash
                    getSharedPreferences("app_prefs", MODE_PRIVATE)
                        .edit()
                        .putString("selected_language", com.example.dosezy.data.model.Language.SYSTEM.name)
                        .commit()
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                        getSystemService(android.app.LocaleManager::class.java)?.applicationLocales =
                            android.os.LocaleList.getEmptyLocaleList()
                    }
                    androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.getEmptyLocaleList())
                } catch (_: Throwable) {}
            }
            defaultHandler?.uncaughtException(thread, throwable)
        }

        setContent {
            val userViewModel: UserViewModel = com.example.dosezy.utils.sharedUserViewModel()
            val currentUser by userViewModel.currentUser.collectAsState()
            val context = androidx.compose.ui.platform.LocalContext.current

            // Read theme from SharedPreferences synchronously to prevent launch flash
            val prefs = remember { context.getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE) }
            val systemInDark = isSystemInDarkTheme()

            // Dynamically resolve theme directly from reactive currentUser state
            val currentTheme = currentUser?.theme ?: when (prefs.getString("theme", "system")) {
                "dark" -> Theme.DARK
                "light" -> Theme.LIGHT
                else -> Theme.SYSTEM
            }

            val isDark = when (currentTheme) {
                Theme.DARK -> true
                Theme.LIGHT -> false
                Theme.SYSTEM -> systemInDark
            }

            LaunchedEffect(currentUser?.theme) {
                currentUser?.theme?.let { theme ->
                    val themeStr = theme.name.lowercase()
                    if (prefs.getString("theme", "system") != themeStr) {
                        prefs.edit().putString("theme", themeStr).apply()
                    }
                }
            }

            LaunchedEffect(currentUser?.language) {
                currentUser?.language?.let { lang ->
                    val currentSaved = com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context)
                    if (currentSaved != lang) {
                        // Guard: Single authoritative locale application path so changing language never triggers double Activity recreation on API 33+ (#BUG-DOUBLE-LOCALE-RECREATE)
                        com.example.dosezy.utils.LocaleHelper.applyLanguage(context, lang, forceRecreate = true)
                    }
                }
            }

            val currentLang = currentUser?.language ?: com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context)
            val currentLocale = com.example.dosezy.utils.LocaleHelper.getLocale(currentLang, context)
            // Guard: Synchronize Locale.getDefault() on cold start and profile switch for API 24-32 ComponentActivity compatibility
            LaunchedEffect(currentLocale) {
                if (java.util.Locale.getDefault() != currentLocale) {
                    java.util.Locale.setDefault(currentLocale)
                }
            }
            val isRtl = currentLocale.language == "ar"
            val layoutDirection = if (isRtl) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr

            val localizedContext = remember(currentLang) {
                com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, currentLang)
            }

            // Guard: Key localizedConfig on LocalConfiguration.current so orientation/split-screen changes propagate screenWidthDp to DosezyTheme
            val baseConfig = LocalConfiguration.current
            val localizedConfig = remember(currentLang, baseConfig) {
                val config = android.content.res.Configuration(baseConfig)
                config.setLocale(currentLocale)
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                    config.setLocales(android.os.LocaleList(currentLocale))
                }
                config.setLayoutDirection(currentLocale)
                config
            }

            // Guard: Omit key(currentLang) around DosezyApp so dynamic language or profile switches keep NavHost back stack intact (#BUG-KEY-NAV-WIPE)
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalLayoutDirection provides layoutDirection,
                androidx.compose.ui.platform.LocalContext provides localizedContext,
                androidx.compose.ui.platform.LocalConfiguration provides localizedConfig
            ) {
                DosezyTheme(
                    darkTheme = isDark,
                    strongBorders = currentUser?.thickerCalendarDayHighlight == true
                ) {
                    androidx.compose.material3.Surface(
                        modifier = androidx.compose.ui.Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        DosezyApp(
                            pendingRouteState = pendingRouteState,
                            onRouteConsumed = { pendingRouteState.value = null },
                            pendingTargetEntryIdState = pendingTargetEntryIdState,
                            onTargetEntryIdConsumed = { pendingTargetEntryIdState.value = null },
                            pendingTargetTimeState = pendingTargetTimeState,
                            onTargetTimeConsumed = { pendingTargetTimeState.value = null },
                            pendingTargetUserIdState = pendingTargetUserIdState,
                            onTargetUserIdConsumed = { pendingTargetUserIdState.value = null }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DosezyApp(
    pendingRouteState: androidx.compose.runtime.State<String?> = androidx.compose.runtime.mutableStateOf(null),
    onRouteConsumed: () -> Unit = {},
    pendingTargetEntryIdState: androidx.compose.runtime.State<String?> = androidx.compose.runtime.mutableStateOf(null),
    onTargetEntryIdConsumed: () -> Unit = {},
    pendingTargetTimeState: androidx.compose.runtime.State<String?> = androidx.compose.runtime.mutableStateOf(null),
    onTargetTimeConsumed: () -> Unit = {},
    pendingTargetUserIdState: androidx.compose.runtime.State<String?> = androidx.compose.runtime.mutableStateOf(null),
    onTargetUserIdConsumed: () -> Unit = {}
) {
    val userViewModel: UserViewModel = com.example.dosezy.utils.sharedUserViewModel()
    val users by userViewModel.users.collectAsState()
    val currentUser by userViewModel.currentUser.collectAsState()
    val isViewModelLoading by userViewModel.isLoading.collectAsState()
    val isOnboardingRestoreInProgress by userViewModel.isOnboardingRestoreInProgress.collectAsState()

    // Guard: Persist initialization flag across Activity recreation (dark mode, font scale) so NavHost back stack is never overwritten with a duplicate home route
    var isInitialized by rememberSaveable { mutableStateOf(false) }

    // Check user data on app start without fixed-timeout false-positive routing to onboarding (#BUG-COLD-START-TIMEOUT)
    LaunchedEffect(users, currentUser, isViewModelLoading) {
        if (!isInitialized && !isViewModelLoading) {
            isInitialized = true
        }
    }

    if (!isInitialized) {
        androidx.compose.material3.Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            com.example.dosezy.ui.components.HomeSkeletonView(
                modifier = Modifier.statusBarsPadding()
            )
        }
        return
    }

    // Guard: Decouple initial onboarding from MainNavAppHost so the main NavGraph is always rooted at "home" and Scaffold innerPadding changes never trigger setGraph() back to onboarding (#BUG-ONBOARDING-SETGRAPH-RESET)
    var isOnboardingComplete by rememberSaveable {
        mutableStateOf(currentUser != null && !isOnboardingRestoreInProgress)
    }

    if (!isOnboardingComplete) {
        OnboardingNavHost(
            userViewModel = userViewModel,
            onOnboardingComplete = { isOnboardingComplete = true }
        )
    } else {
        MainNavAppHost(
            userViewModel = userViewModel,
            pendingRouteState = pendingRouteState,
            onRouteConsumed = onRouteConsumed,
            pendingTargetEntryIdState = pendingTargetEntryIdState,
            onTargetEntryIdConsumed = onTargetEntryIdConsumed,
            pendingTargetTimeState = pendingTargetTimeState,
            onTargetTimeConsumed = onTargetTimeConsumed,
            pendingTargetUserIdState = pendingTargetUserIdState,
            onTargetUserIdConsumed = onTargetUserIdConsumed
        )
    }
}

@Composable
private fun OnboardingNavHost(
    userViewModel: UserViewModel,
    onOnboardingComplete: () -> Unit
) {
    val navController = rememberNavController()
    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val currentUser by userViewModel.currentUser.collectAsState()
    val isOnboardingRestoreInProgress by userViewModel.isOnboardingRestoreInProgress.collectAsState()
    var hasVisitedPostIntroStep by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

    // Guard: Exit onboarding if user data arrives while stranded on welcome step 1 before advancing past intro; never kick user out when stepping back from Steps 3-6 (#162)
    LaunchedEffect(currentUser?.userId, currentBackStackEntry, isOnboardingRestoreInProgress) {
        val currentFrame = currentBackStackEntry?.arguments?.getString("frameNumber")?.toIntOrNull() ?: 1
        if (currentFrame >= 3) {
            hasVisitedPostIntroStep = true
        }
        if (currentUser != null &&
            currentBackStackEntry?.destination?.route == "newuser/{frameNumber}" &&
            currentFrame == 1 &&
            !hasVisitedPostIntroStep &&
            !isOnboardingRestoreInProgress
        ) {
            onOnboardingComplete()
        }
    }

    // Guard: Remember onboarding NavGraph once per controller so recompositions never recreate the graph mid-transition
    val onboardingGraph = remember(navController) {
        navController.createGraph(startDestination = "newuser/1") {
            composable(
                route = "newuser/{frameNumber}",
                arguments = listOf(
                    androidx.navigation.navArgument("frameNumber") {
                        type = androidx.navigation.NavType.StringType
                        defaultValue = "1"
                    }
                )
            ) { backStackEntry ->
                val frame = backStackEntry.arguments?.getString("frameNumber")?.toIntOrNull() ?: 1

                NewUserScreen(
                    navController = navController,
                    currentFrame = frame,
                    onNext = { nextFrame ->
                        val totalSteps = com.example.dosezy.ui.screens.resolveOnboardingTotalSteps(isCreatingNewProfile = false)
                        if (nextFrame <= totalSteps) {
                            navController.navigateSafely("newuser/$nextFrame")
                        } else {
                            onOnboardingComplete()
                        }
                    },
                    onSkip = onOnboardingComplete,
                    onCompleteOnboarding = onOnboardingComplete,
                    isCreatingNewProfile = false
                )
            }
            composable("cloud_setup") {
                CloudSetupScreen(navController)
            }
        }
    }

    NavHost(
        navController = navController,
        graph = onboardingGraph,
        modifier = Modifier.fillMaxSize(),
        enterTransition = { fadeIn(animationSpec = tween(140, easing = LinearEasing)) },
        exitTransition = { fadeOut(animationSpec = tween(140, easing = LinearEasing)) },
        popEnterTransition = { fadeIn(animationSpec = tween(140, easing = LinearEasing)) },
        popExitTransition = { fadeOut(animationSpec = tween(140, easing = LinearEasing)) }
    )
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun MainNavAppHost(
    userViewModel: UserViewModel,
    pendingRouteState: androidx.compose.runtime.State<String?>,
    onRouteConsumed: () -> Unit,
    pendingTargetEntryIdState: androidx.compose.runtime.State<String?>,
    onTargetEntryIdConsumed: () -> Unit,
    pendingTargetTimeState: androidx.compose.runtime.State<String?>,
    onTargetTimeConsumed: () -> Unit,
    pendingTargetUserIdState: androidx.compose.runtime.State<String?>,
    onTargetUserIdConsumed: () -> Unit
) {
    val navController = rememberNavController()
    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = currentBackStackEntry?.destination
    val currentUser by userViewModel.currentUser.collectAsState()
    var lastObservedUserId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }

    // Guard: Clear saved per-tab nested back stacks whenever switching profiles so Profile A's nested routes never reopen under Profile B
    LaunchedEffect(currentUser?.userId) {
        val activeUserId = currentUser?.userId ?: return@LaunchedEffect
        val previousUserId = lastObservedUserId
        if (previousUserId != null && previousUserId != activeUserId) {
            listOf("home", "schedule", "medicines", "menu").forEach { tabRoute ->
                runCatching { navController.clearBackStack(tabRoute) }
            }
            if (navController.currentDestination?.route != "home") {
                navController.navigate("home") {
                    popUpTo("home") {
                        inclusive = false
                        saveState = false
                    }
                    restoreState = false
                    launchSingleTop = true
                }
            }
        }
        lastObservedUserId = activeUserId
    }

    // Guard: Render AppPromptCoordinator only inside MainNavAppHost after active profile exists so POST_NOTIFICATIONS never fires over loading skeleton or onboarding
    if (currentUser != null) {
        AppPromptCoordinator(
            currentUser = currentUser,
            preferencesDataStore = userViewModel.preferencesDataStore
        )
    }

    // Guard: Wait until any pending switch_to_user_id matches currentUser, and navigate cleanly without restoring stale nested tab routes (#137)
    LaunchedEffect(pendingRouteState.value, pendingTargetUserIdState.value, currentUser?.userId) {
        val target = pendingRouteState.value
        val awaitedUserId = pendingTargetUserIdState.value
        val activeUser = currentUser
        if (target != null && activeUser != null && (awaitedUserId == null || awaitedUserId == activeUser.userId)) {
            onRouteConsumed()
            if (target in listOf("home", "schedule", "medicines")) {
                navController.navigate(target) {
                    popUpTo("home") {
                        inclusive = false
                        saveState = false
                    }
                    restoreState = false
                    launchSingleTop = true
                }
            }
        }
    }

    // Show navigation bar only for main screens
    val showBottomBar = currentDestination?.route in listOf("home", "schedule", "medicines", "menu")

    // Guard: Remember mainNavGraph once per navController so Scaffold innerPadding changes never allocate a new builder or trigger setGraph() (#BUG-ONBOARDING-SETGRAPH-RESET)
    val mainNavGraph = remember(navController) {
        navController.createGraph(startDestination = "home") {
            // Main Screens
            composable("home") {
                HomeScreen(
                    navController = navController,
                    shouldRefresh = false,
                    targetEntryId = pendingTargetEntryIdState.value,
                    targetTime = pendingTargetTimeState.value,
                    targetUserId = pendingTargetUserIdState.value,
                    onTargetScrolled = {
                        onTargetEntryIdConsumed()
                        onTargetTimeConsumed()
                        onTargetUserIdConsumed()
                    }
                )
            }
            composable("schedule") {
                ScheduleScreen(navController = navController)
            }
            composable("medicines") {
                MedicinesScreen(navController)
            }
            composable("menu") {
                MenuScreen(navController)
            }

            // Debug Screen
            composable("debug") {
                DebugScreen()
            }

            // Profile Management Screens
            composable("manage_profile") {
                ManageProfileScreen(navController)
            }
            composable("switch_profile") {
                SwitchProfileScreen(navController)
            }

            // Medicine Management Screens
            composable("add_med") {
                AddMedScreen(navController)
            }
            composable("edit_med/{medicineId}") { backStackEntry ->
                val medicineId = backStackEntry.arguments?.getString("medicineId")
                EditMedScreen(
                    navController = navController,
                    medicineId = medicineId
                )
            }

            // Analytics & Medicine History Screens
            composable("analytics") {
                AnalyticsScreen(navController)
            }
            composable("medicine_history/{medicineId}") { backStackEntry ->
                val medicineId = backStackEntry.arguments?.getString("medicineId") ?: ""
                MedicineHistoryScreen(
                    navController = navController,
                    medicineId = medicineId
                )
            }

            // Support Screens
            composable("emergency") {
                EmergencyScreen(navController)
            }
            composable("help_support") {
                HelpSupportScreen(navController)
            }
            composable("faq") {
                FaqScreen(navController)
            }
            composable("about") {
                AboutScreen(navController)
            }
            composable("preferences") {
                PreferencesScreen(navController)
            }

            composable("backup_restore") {
                BackupRestoreScreen(navController)
            }
            composable("cloud_setup") {
                CloudSetupScreen(navController)
            }
            composable("caregiver_sharing") {
                CaregiverSharingScreen(navController)
            }

            // Dedicated Pharmacy Refill Order Subscreen (#155)
            composable("pharmacy_order") {
                PharmacyOrderScreen(navController)
            }

            // Create New Profile Flow (from Switch Profile screen)
            composable("create_profile/{frameNumber}") { backStackEntry ->
                val frame = backStackEntry.arguments?.getString("frameNumber")?.toIntOrNull() ?: 1

                NewUserScreen(
                    navController = navController,
                    currentFrame = frame,
                    onNext = { nextFrame ->
                        if (nextFrame <= 3) {
                            navController.navigateSafely("create_profile/$nextFrame")
                        } else {
                            // Profile creation complete - go back to switch profile
                            navController.popBackStack("switch_profile", false)
                        }
                    },
                    onSkip = {
                        // Skip profile creation - go back to switch profile
                        navController.popBackStack("switch_profile", false)
                    },
                    isCreatingNewProfile = true // This is creating from switch screen
                )
            }
        }
    }

    androidx.compose.material3.Scaffold(
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                CustomNavigationBar(
                    navController = navController,
                    currentDestination = currentDestination,
                    hideAddButton = currentUser?.hideAddMedicineNavButton == true
                )
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            graph = mainNavGraph,
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
                // Guard: Consume Scaffold bottomBar insets so child screens using imePadding()/navigationBarsPadding() do not double-pad (#BUG-INSET-DOUBLE-PAD)
                .consumeWindowInsets(innerPadding),
            // Guard: 140ms lightweight micro-fade provides buttery-smooth page switches and masks composition measurement hitches on older devices
            enterTransition = { fadeIn(animationSpec = tween(140, easing = LinearEasing)) },
            exitTransition = { fadeOut(animationSpec = tween(140, easing = LinearEasing)) },
            popEnterTransition = { fadeIn(animationSpec = tween(140, easing = LinearEasing)) },
            popExitTransition = { fadeOut(animationSpec = tween(140, easing = LinearEasing)) }
        )
    }
}