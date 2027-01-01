/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.material3.Text
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.example.dosezy.R
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.export.BackupRestoreManager
import com.example.dosezy.data.model.Gender
import com.example.dosezy.data.model.User
import com.example.dosezy.data.repository.ScheduleRepository
import com.example.dosezy.ui.components.ImportSourceDialog
import com.example.dosezy.ui.components.ProfileImportDialog
import com.example.dosezy.ui.components.navigateSafely
import com.example.dosezy.ui.components.popBackStackSafe
import com.example.dosezy.ui.screens.newuser.ExistingProfilesModal
import com.example.dosezy.ui.screens.newuser.FeaturesPage
import com.example.dosezy.ui.screens.newuser.NewUserBottomBar
import com.example.dosezy.ui.screens.newuser.ProfileSetupPage
import com.example.dosezy.ui.screens.newuser.ProgressDot
import com.example.dosezy.ui.screens.newuser.SetupAlarmsStep
import com.example.dosezy.ui.screens.newuser.SetupAppearanceStep
import com.example.dosezy.ui.screens.newuser.SetupHabitsStep
import com.example.dosezy.ui.screens.newuser.WelcomePage
import com.example.dosezy.ui.viewmodels.NewUserViewModel
import com.example.dosezy.ui.viewmodels.UserViewModel
import com.example.dosezy.utils.sharedUserViewModel

internal const val ONBOARDING_TOTAL_STEPS_FIRST_USER = 6
internal const val ONBOARDING_TOTAL_STEPS_SECONDARY_PROFILE = 3

internal enum class OnboardingSkipAction {
    NONE,
    JUMP_TO_PROFILE,
    COMPLETE_ONBOARDING
}

internal fun resolveOnboardingTotalSteps(isCreatingNewProfile: Boolean): Int =
    if (isCreatingNewProfile) ONBOARDING_TOTAL_STEPS_SECONDARY_PROFILE else ONBOARDING_TOTAL_STEPS_FIRST_USER

internal fun resolveOnboardingSkipAction(
    currentFrame: Int,
    isCreatingNewProfile: Boolean,
    hasSavedUser: Boolean
): OnboardingSkipAction {
    if (isCreatingNewProfile) return OnboardingSkipAction.NONE
    if (hasSavedUser) return OnboardingSkipAction.COMPLETE_ONBOARDING
    return if (currentFrame in 1..2) OnboardingSkipAction.JUMP_TO_PROFILE else OnboardingSkipAction.NONE
}

// Guard: Exit nested "onboarding" graph atomically without popping root NavGraph(id=0), updating startDestination to "home" synchronously (#BUG-ONBOARDING-ROOT-POP)
internal fun NavController.exitOnboardingTo(targetRoute: String = "home") {
    if (graph.findNode("home") != null && graph.startDestinationRoute != "home") {
        graph.setStartDestination("home")
    }
    navigate(targetRoute) {
        popUpTo("onboarding") { inclusive = true }
        launchSingleTop = true
    }
}

/**
 * Screen coordinating the multi-step user onboarding and profile creation flow.
 * Refactored to delegate state management to NewUserViewModel and modular step components.
 */
@Composable
fun NewUserScreen(
    navController: NavController,
    currentFrame: Int,
    onNext: (Int) -> Unit,
    onSkip: () -> Unit = {},
    onCompleteOnboarding: (() -> Unit)? = null,
    isCreatingNewProfile: Boolean = false,
    // Guard: Use activity-scoped sharedUserViewModel() so onboarding and profile creation mutations sync immediately across the entire app
    userViewModel: UserViewModel = sharedUserViewModel(),
    newUserViewModel: NewUserViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val users by userViewModel.users.collectAsState()
    val currentUser by userViewModel.currentUser.collectAsState()
    val totalSteps = resolveOnboardingTotalSteps(isCreatingNewProfile)
    val skipAction = resolveOnboardingSkipAction(
        currentFrame = currentFrame,
        isCreatingNewProfile = isCreatingNewProfile,
        hasSavedUser = !isCreatingNewProfile && currentUser != null
    )

    val database = remember { DosezyDatabase.getInstance(context) }
    val scheduleRepository = remember { ScheduleRepository(database) }
    val backupManager = remember { BackupRestoreManager(context, database, scheduleRepository) }

    val isImporting by newUserViewModel.isImporting.collectAsState()
    val loadingMessage by newUserViewModel.loadingMessage.collectAsState()
    val inspectionResult by newUserViewModel.inspectionResult.collectAsState()
    val isSavingProfile by newUserViewModel.isSavingProfile.collectAsState()
    val restoreOutcome by newUserViewModel.restoreOutcome.collectAsState()
    val profileSaveOutcome by newUserViewModel.profileSaveOutcome.collectAsState()

    var completeProfileSetup by remember { mutableStateOf({}) }
    var profileSaveErrorEpoch by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }
    var showExistingProfiles by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showImportSourceDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

    // Guard: Return cleanly via popBackStackSafe when creating a secondary profile; delegate initial onboarding exit when hosted outside main NavGraph (#BUG-ONBOARDING-SETGRAPH-RESET)
    BackHandler(enabled = currentFrame == 1 && (isCreatingNewProfile || users.isNotEmpty())) {
        if (isCreatingNewProfile) {
            navController.popBackStackSafe()
        } else if (onCompleteOnboarding != null) {
            onCompleteOnboarding()
        } else {
            navController.exitOnboardingTo("switch_profile")
        }
    }

    // Guard: Intercept system back press when existing profiles modal is displayed so back gesture dismisses the modal (#BUG-PROFILES-MODAL-BACK)
    BackHandler(enabled = showExistingProfiles) {
        showExistingProfiles = false
    }

    val prefs = remember { context.getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE) }
    var isDisclaimerAccepted by remember {
        mutableStateOf(prefs.getBoolean("legal_disclaimer_accepted_v1", false))
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    // Guard: Consume ViewModel completion events in RESUMED lifecycle so pre-rotation async callbacks or STARTED nav transitions never drop popBackStack (#1)
    LaunchedEffect(profileSaveOutcome) {
        when (profileSaveOutcome) {
            is NewUserViewModel.ProfileSaveOutcome.Saved -> {
                if (isCreatingNewProfile) {
                    val backStackEntry = navController.currentBackStackEntry
                    if (backStackEntry != null) {
                        backStackEntry.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                            if (profileSaveOutcome is NewUserViewModel.ProfileSaveOutcome.Saved) {
                                newUserViewModel.consumeProfileSaveOutcome()
                                navController.popBackStack("switch_profile", false)
                            }
                        }
                    } else {
                        newUserViewModel.consumeProfileSaveOutcome()
                        navController.popBackStack("switch_profile", false)
                    }
                } else {
                    newUserViewModel.consumeProfileSaveOutcome()
                    onNext(4)
                }
            }
            is NewUserViewModel.ProfileSaveOutcome.Failed -> {
                newUserViewModel.consumeProfileSaveOutcome()
                profileSaveErrorEpoch++
                snackbarHostState.showSnackbar(context.getString(R.string.form_error_fix_fields))
            }
            null -> Unit
        }
    }

    LaunchedEffect(restoreOutcome) {
        when (val outcome = restoreOutcome) {
            is NewUserViewModel.RestoreOutcome.Done -> {
                newUserViewModel.consumeRestoreOutcome()
                userViewModel.setOnboardingRestoreInProgress(false)
                Toast.makeText(context, outcome.message, Toast.LENGTH_LONG).show()
                if (outcome.success && outcome.targetUser != null) {
                    userViewModel.setCurrentUser(outcome.targetUser)
                    if (isCreatingNewProfile) {
                        navController.navigate("home") {
                            popUpTo("home") { inclusive = true }
                            launchSingleTop = true
                        }
                    } else {
                        onCompleteOnboarding?.invoke() ?: navController.exitOnboardingTo("home")
                    }
                }
            }
            null -> Unit
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            newUserViewModel.inspectBackup(
                uri = uri,
                backupManager = backupManager,
                inspectingMessage = context.getString(R.string.backup_status_inspecting)
            ) { inspect ->
                if (!inspect.success || inspect.profiles.isEmpty()) {
                    Toast.makeText(
                        context,
                        inspect.message.ifEmpty { context.getString(R.string.backup_status_no_profiles) },
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { com.example.dosezy.ui.components.DosezySnackbarHost(snackbarHostState) },
        bottomBar = {
            NewUserBottomBar(
                currentFrame = currentFrame,
                existingUsers = users,
                totalSteps = totalSteps,
                isCreatingNewProfile = isCreatingNewProfile,
                onBack = {
                    if (currentFrame > 1) {
                        navController.popBackStackSafe()
                    } else if (isCreatingNewProfile) {
                        navController.popBackStackSafe()
                    } else if (users.isNotEmpty()) {
                        if (onCompleteOnboarding != null) {
                            onCompleteOnboarding()
                        } else {
                            navController.exitOnboardingTo("switch_profile")
                        }
                    } else {
                        navController.popBackStackSafe()
                    }
                },
                onNext = { onNext(currentFrame + 1) },
                onCompleteProfileSetup = {
                    completeProfileSetup()
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Dedicated OnboardingTopBar matching main pages' TopBar geometry, with fixed row height and squircle Skip frame (#162)
                OnboardingTopBar(
                    currentFrame = currentFrame,
                    totalSteps = totalSteps,
                    skipAction = skipAction,
                    onSkipClick = {
                        when (skipAction) {
                            OnboardingSkipAction.JUMP_TO_PROFILE -> onNext(3)
                            OnboardingSkipAction.COMPLETE_ONBOARDING -> {
                                onSkip()
                                if (onCompleteOnboarding == null) {
                                    navController.exitOnboardingTo("home")
                                }
                            }
                            OnboardingSkipAction.NONE -> Unit
                        }
                    }
                )

                AnimatedContent(
                    targetState = currentFrame,
                    modifier = Modifier
                        .weight(1f)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                    transitionSpec = {
                        val forward = targetState >= initialState
                        if (forward) {
                            (slideInHorizontally(tween(240)) { it / 4 } + fadeIn(tween(220)))
                                .togetherWith(slideOutHorizontally(tween(240)) { -it / 4 } + fadeOut(tween(180)))
                        } else {
                            (slideInHorizontally(tween(240)) { -it / 4 } + fadeIn(tween(220)))
                                .togetherWith(slideOutHorizontally(tween(240)) { it / 4 } + fadeOut(tween(180)))
                        }
                    },
                    label = "onboarding_step_transition"
                ) { frame ->
                    when (frame) {
                        1 -> WelcomePage(
                            onImportBackup = { showImportSourceDialog = true }
                        )
                        2 -> FeaturesPage()
                        3 -> ProfileSetupPage(
                            isDefaultUser = !isCreatingNewProfile && (users.isEmpty() || users.none { it.isCurrentUser }),
                            existingUser = if (!isCreatingNewProfile) currentUser else null,
                            saveErrorEpoch = profileSaveErrorEpoch,
                            onComplete = { user ->
                                // Guard: Persist via NewUserViewModel StateFlow so async completion survives Activity recreation
                                newUserViewModel.submitProfile(
                                    userViewModel = userViewModel,
                                    user = user,
                                    updateExisting = !isCreatingNewProfile && currentUser != null
                                )
                            },
                            onValidationChange = { isValid ->
                                newUserViewModel.setProfileValid(isValid)
                            },
                            onValidationError = {
                                coroutineScope.launch {
                                    snackbarHostState.showSnackbar(context.getString(R.string.form_error_fix_fields))
                                }
                            },
                            setCompleteAction = { action ->
                                completeProfileSetup = action
                            }
                        )
                        4 -> SetupAlarmsStep(
                            currentUser = currentUser,
                            onUpdateUser = { transform -> userViewModel.updateCurrentUser(transform = transform) }
                        )
                        5 -> SetupAppearanceStep(
                            currentUser = currentUser,
                            onUpdateUser = { transform -> userViewModel.updateCurrentUser(transform = transform) }
                        )
                        else -> SetupHabitsStep(
                            currentUser = currentUser,
                            onUpdateUser = { transform -> userViewModel.updateCurrentUser(transform = transform) }
                        )
                    }
                }
            }
            if (!isDisclaimerAccepted) {
                // Guard: Require explicit legal and medical disclaimer acceptance before user creates health profile (#FDA, #MDR)
                com.example.dosezy.ui.components.MedicalDisclaimerDialog(
                    onAccept = {
                        prefs.edit().putBoolean("legal_disclaimer_accepted_v1", true).apply()
                        isDisclaimerAccepted = true
                    }
                )
            }

            if (showImportSourceDialog) {
                ImportSourceDialog(
                    onDismiss = { showImportSourceDialog = false },
                    onConnectInstance = { navController.navigateSafely("cloud_setup") },
                    onSelectLocalFile = {
                        // Guard: Handle devices/work-profiles lacking an ACTION_OPEN_DOCUMENT handler without crashing
                        try {
                            importLauncher.launch(
                                arrayOf(
                                    "application/zip",
                                    "application/x-zip-compressed",
                                    "application/octet-stream",
                                    "*/*"
                                )
                            )
                        } catch (_: Exception) {
                            Toast.makeText(
                                context,
                                context.getString(R.string.err_cannot_open_link),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                )
            }

            if (inspectionResult != null) {
                ProfileImportDialog(
                    inspectionResult = inspectionResult!!,
                    onDismiss = {
                        val staleDir = inspectionResult?.tempDir
                        newUserViewModel.setInspectionResult(null)
                        if (staleDir != null) {
                            coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                try { staleDir.deleteRecursively() } catch (_: Exception) {}
                            }
                        }
                    },
                    onConfirmImport = { decisions ->
                        val tempDir = inspectionResult!!.tempDir!!
                        newUserViewModel.setInspectionResult(null)
                        userViewModel.setOnboardingRestoreInProgress(true)
                        newUserViewModel.executeRestore(
                            tempDir = tempDir,
                            decisions = decisions,
                            backupManager = backupManager,
                            restoringMessage = context.getString(R.string.backup_status_restoring)
                        )
                    }
                )
            }

            if (showExistingProfiles) {
                ExistingProfilesModal(
                    users = users,
                    onSelectUser = { user ->
                        userViewModel.setCurrentUser(user)
                    },
                    onClose = { showExistingProfiles = false },
                    navController = navController
                )
            }

            // In-Front Modal Loading Dialog to eliminate awkward pause / freeze perception
            if (isImporting) {
                androidx.compose.ui.window.Dialog(
                    onDismissRequest = {},
                    properties = androidx.compose.ui.window.DialogProperties(
                        dismissOnBackPress = false,
                        dismissOnClickOutside = false
                    )
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                        shadowElevation = 8.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(24.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp),
                                strokeWidth = 3.dp
                            )
                            Text(
                                text = loadingMessage ?: stringResource(R.string.backup_status_inspecting),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingTopBar(
    currentFrame: Int,
    totalSteps: Int,
    skipAction: OnboardingSkipAction,
    onSkipClick: () -> Unit
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val borderColor = if (isDark) Color(0xFF303235) else Color(0xFFD1D5DB)
    val shape = RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .drawBehind {
                val strokeWidth = 1.dp.toPx()
                val r = 16.dp.toPx()
                val path = Path().apply {
                    moveTo(0f, size.height - r)
                    arcTo(Rect(0f, size.height - r * 2, r * 2, size.height), startAngleDegrees = 180f, sweepAngleDegrees = -90f, forceMoveTo = false)
                    lineTo(size.width - r, size.height)
                    arcTo(Rect(size.width - r * 2, size.height - r * 2, size.width, size.height), startAngleDegrees = 90f, sweepAngleDegrees = -90f, forceMoveTo = false)
                    lineTo(size.width, size.height - r)
                }
                drawPath(path = path, color = borderColor, style = Stroke(width = strokeWidth))
            }
    ) {
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .height(56.dp)
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (step in 1..totalSteps) {
                    ProgressDot(active = step == currentFrame)
                }
                Text(
                    text = stringResource(R.string.setup_step_progress_format, currentFrame, totalSteps),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }

            if (skipAction != OnboardingSkipAction.NONE) {
                // Guard: Framed squircle Skip button matching Today button geometry while keeping 56.dp TopBar height fixed (#162)
                Surface(
                    onClick = onSkipClick,
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    border = com.example.dosezy.ui.theme.dosezyStrongBorder(
                        color = MaterialTheme.colorScheme.primary,
                        width = 1.dp,
                        alpha = 0.45f
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = 36.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.setup_skip),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------------------------------------------
// Backward-compatible composable delegates & previews
// -------------------------------------------------------------------------------------------------

@Composable
fun WelcomePage(onImportBackup: () -> Unit = {}) =
    com.example.dosezy.ui.screens.newuser.WelcomePage(onImportBackup)

@Composable
fun FeaturesPage() =
    com.example.dosezy.ui.screens.newuser.FeaturesPage()

@Composable
fun ProfileSetupPage(
    onComplete: (User) -> Unit,
    isDefaultUser: Boolean = false,
    onValidationChange: (Boolean) -> Unit = {},
    onValidationError: (() -> Unit)? = null,
    setCompleteAction: (() -> Unit) -> Unit = {}
) = com.example.dosezy.ui.screens.newuser.ProfileSetupPage(
    onComplete = onComplete,
    isDefaultUser = isDefaultUser,
    onValidationChange = onValidationChange,
    onValidationError = onValidationError,
    setCompleteAction = setCompleteAction
)

@Composable
fun NewUserBottomBar(
    currentFrame: Int,
    existingUsers: List<User>,
    onBack: () -> Unit,
    onNext: () -> Unit,
    onCompleteProfileSetup: () -> Unit = {}
) = com.example.dosezy.ui.screens.newuser.NewUserBottomBar(
    currentFrame = currentFrame,
    existingUsers = existingUsers,
    onBack = onBack,
    onNext = onNext,
    onCompleteProfileSetup = onCompleteProfileSetup
)

@Composable
fun ExistingProfilesModal(
    users: List<User>,
    onSelectUser: (User) -> Unit,
    onClose: () -> Unit,
    navController: NavController
) = com.example.dosezy.ui.screens.newuser.ExistingProfilesModal(
    users = users,
    onSelectUser = onSelectUser,
    onClose = onClose,
    navController = navController
)

@Composable
fun ProfileItem(user: User, onClick: () -> Unit, modifier: Modifier = Modifier) =
    com.example.dosezy.ui.screens.newuser.ProfileItem(user = user, onClick = onClick, modifier = modifier)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GenderDropdown(
    selectedGender: Gender?,
    onGenderSelected: (Gender) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    isError: Boolean = false
) = com.example.dosezy.ui.screens.newuser.GenderDropdown(
    selectedGender = selectedGender,
    onGenderSelected = onGenderSelected,
    expanded = expanded,
    onExpandedChange = onExpandedChange,
    modifier = modifier,
    isError = isError
)

@Composable
fun FeatureItem(icon: ImageVector, title: String, description: String) =
    com.example.dosezy.ui.screens.newuser.FeatureItem(icon = icon, title = title, description = description)

@Composable
fun ProgressDot(active: Boolean) =
    com.example.dosezy.ui.screens.newuser.ProgressDot(active = active)

@Preview(name = "Welcome Page")
@Composable
fun PreviewWelcomePage() {
    MaterialTheme {
        WelcomePage()
    }
}

@Preview(name = "Features Page")
@Composable
fun PreviewFeaturesPage() {
    MaterialTheme {
        FeaturesPage()
    }
}

@Preview(name = "Profile Setup Page")
@Composable
fun PreviewProfileSetupPage() {
    MaterialTheme {
        ProfileSetupPage(onComplete = {})
    }
}