package com.example.dosezy.ui.subscreens

import androidx.activity.compose.BackHandler
import com.example.dosezy.ui.components.popBackStackSafe
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester

import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults

import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import com.example.dosezy.ui.theme.dosezyFieldUnfocusedBorderColor
import com.example.dosezy.ui.theme.dosezyStrongBorder
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import androidx.compose.ui.res.stringResource
import com.example.dosezy.R
import com.example.dosezy.data.model.Gender
import com.example.dosezy.data.model.getLocalizedName
import com.example.dosezy.data.model.normalizeArabicDigits
import com.example.dosezy.ui.components.ManageProfileSkeletonView
import com.example.dosezy.ui.components.ProfilePicturePicker
import com.example.dosezy.ui.components.TopBar
import com.example.dosezy.ui.viewmodels.UserViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ManageProfileScreen(navController: NavController) {
    val userViewModel: UserViewModel = com.example.dosezy.utils.sharedUserViewModel()
    val currentUser by userViewModel.currentUser.collectAsState()
    val users by userViewModel.users.collectAsState()
    val isLoading by userViewModel.isLoading.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    val context = androidx.compose.ui.platform.LocalContext.current
    val focusManager = LocalFocusManager.current

    var showDeleteDialog by remember { mutableStateOf(false) }

    // Guard: Persist form state across Activity recreation / camera process death (#BUG-FORM-STATE-LOSS)
    var fullName by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var age by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var gender by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.nullableEnumSaver<Gender>()) { mutableStateOf<Gender?>(null) }
    var contactNumber by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var allergies by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var medicalConditions by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var profilePicPath by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var avatarIcon by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var avatarColor by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val createdDraftImages = androidx.compose.runtime.saveable.rememberSaveable(saver = com.example.dosezy.utils.FormStateSavers.StringSnapshotListSaver) { androidx.compose.runtime.mutableStateListOf<String>() }
    var isSaved by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }

    androidx.compose.runtime.DisposableEffect(currentUser?.userId) {
        onDispose {
            // Guard: Skip cleanup across Activity configuration changes so saved avatar drafts survive recreation (#BUG-FORM-STATE-LOSS)
            if (com.example.dosezy.utils.findActivityOrNull(context)?.isChangingConfigurations == true) return@onDispose
            val keepPath = if (isSaved) profilePicPath else currentUser?.profilePicPath
            createdDraftImages.forEach { draft ->
                if (draft != keepPath && draft != currentUser?.profilePicPath) {
                    com.example.dosezy.ui.components.deleteOldImage(context, draft)
                }
            }
        }
    }
    var showGenderDropdown by remember { mutableStateOf(false) }

    // Validation states
    var fullNameError by remember { mutableStateOf(false) }
    var ageError by remember { mutableStateOf(false) }
    var genderError by remember { mutableStateOf(false) }

    // Skeleton loader state
    var isDataLoaded by remember { mutableStateOf(false) }
    var hydratedUserId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }

    // Guard: Hydrate form fields only once per userId so background DB writes do not wipe unsaved edits
    LaunchedEffect(currentUser, isLoading) {
        val user = currentUser
        if (user != null) {
            if (hydratedUserId != user.userId) {
                fullName = user.fullName
                age = user.age.toString()
                gender = user.gender
                contactNumber = user.contactNumber
                allergies = user.allergies ?: ""
                medicalConditions = user.medicalConditions ?: ""
                profilePicPath = user.profilePicPath
                avatarIcon = user.avatarIcon
                avatarColor = user.avatarColor
                hydratedUserId = user.userId
                kotlinx.coroutines.delay(120L)
            }
            isDataLoaded = true
        } else if (!isLoading) {
            isDataLoaded = true
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopBar(
                navController = navController,
                currentUser = currentUser,
                title = androidx.compose.ui.res.stringResource(com.example.dosezy.R.string.manage_profile_title),
                showBackButton = true,
                actions = {}
            )
        },
        snackbarHost = { com.example.dosezy.ui.components.DosezySnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            Crossfade(
                targetState = isDataLoaded && !isLoading,
                animationSpec = tween(250),
                label = "profile_skeleton_crossfade"
            ) { dataReady ->
            if (!dataReady) {
                ManageProfileSkeletonView()
            } else {
                val scrollState = rememberScrollState()
                val coroutineScope = rememberCoroutineScope()
                val nameRequester = remember { BringIntoViewRequester() }
                val ageRequester = remember { BringIntoViewRequester() }
                val genderRequester = remember { BringIntoViewRequester() }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            focusManager.clearFocus()
                        }
                        .verticalScroll(scrollState)
                        .padding(24.dp)
                ) {
                    // Profile Picture Section
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        ProfilePicturePicker(
                            profilePicPath = profilePicPath,
                            onProfilePictureSelected = { path ->
                                createdDraftImages.filter { it != path && it != currentUser?.profilePicPath }.forEach { draft ->
                                    com.example.dosezy.ui.components.deleteOldImage(context, draft)
                                }
                                createdDraftImages.removeAll { it != path }
                                profilePicPath = path
                            },
                            modifier = Modifier.fillMaxWidth(),
                            onDraftImageCreated = { draftPath -> createdDraftImages.add(draftPath) },
                            avatarIcon = avatarIcon,
                            avatarColor = avatarColor,
                            fullName = fullName,
                            onAvatarSelected = { icon, colorHex ->
                                avatarIcon = icon
                                avatarColor = colorHex
                            }
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = when {
                                profilePicPath != null -> stringResource(R.string.profile_change_pic)
                                avatarIcon != null -> stringResource(R.string.profile_change_avatar_caption)
                                else -> stringResource(R.string.profile_upload_pic_or_avatar)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }

                    Spacer(modifier = Modifier.height(32.dp))

                    // Form Fields
                    // Name Field
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .bringIntoViewRequester(nameRequester)
                    ) {
                        OutlinedTextField(
                            value = fullName,
                            onValueChange = {
                                fullName = it
                                fullNameError = it.isBlank()
                            },
                            label = { Text(stringResource(R.string.profile_full_name) + " *") },
                            placeholder = { Text(stringResource(R.string.profile_name_placeholder)) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = if (fullNameError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = dosezyFieldUnfocusedBorderColor(isError = fullNameError),
                                errorBorderColor = MaterialTheme.colorScheme.error
                            ),
                            isError = fullNameError,
                            singleLine = true
                        )
                        if (fullNameError) {
                            Text(
                                text = stringResource(R.string.profile_name_required),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(start = 16.dp, top = 4.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Age Field
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .bringIntoViewRequester(ageRequester)
                    ) {
                        OutlinedTextField(
                            value = age,
                            onValueChange = {
                                if (it.all { char -> char.isDigit() } && it.length <= 3) {
                                    age = it
                                    ageError = it.isBlank() || (it.normalizeArabicDigits().toIntOrNull() ?: 0) <= 0
                                }
                            },
                            label = { Text(stringResource(R.string.profile_age) + " *") },
                            modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = if (ageError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = dosezyFieldUnfocusedBorderColor(isError = ageError),
                                errorBorderColor = MaterialTheme.colorScheme.error
                            ),
                            isError = ageError,
                            singleLine = true
                        )
                        if (ageError) {
                            Text(
                                text = stringResource(R.string.profile_age_required),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(start = 16.dp, top = 4.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Gender Field
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .bringIntoViewRequester(genderRequester)
                    ) {

                        GenderDropdown(
                            selectedGender = gender,
                            onGenderSelected = {
                                gender = it
                                genderError = false
                            },
                            expanded = showGenderDropdown,
                            onExpandedChange = { showGenderDropdown = it },
                            modifier = Modifier.fillMaxWidth(),
                            isError = genderError
                        )
                        if (genderError) {
                            Text(
                                text = stringResource(R.string.profile_gender_required),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(start = 16.dp, top = 4.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Contact Number Field
                    Column {
                        OutlinedTextField(
                            value = contactNumber,
                            onValueChange = { contactNumber = it },
                            label = { Text(stringResource(R.string.profile_contact_number)) },
                            modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = dosezyFieldUnfocusedBorderColor()
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Allergies Field
                    Column {
                        OutlinedTextField(
                            value = allergies,
                            onValueChange = { allergies = it },
                            label = { Text(stringResource(R.string.profile_allergies)) },
                            placeholder = { Text(stringResource(R.string.profile_allergies_placeholder)) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = dosezyFieldUnfocusedBorderColor()
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Medical Conditions Field
                    Column {
                        OutlinedTextField(
                            value = medicalConditions,
                            onValueChange = { medicalConditions = it },
                            label = { Text(stringResource(R.string.profile_medical_conditions)) },
                            placeholder = { Text(stringResource(R.string.profile_medical_conditions_placeholder)) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = dosezyFieldUnfocusedBorderColor()
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(32.dp))

                    val updatedSuccessStr = stringResource(R.string.profile_updated_success)

                    val parsedAge = age.normalizeArabicDigits().toIntOrNull() ?: 0
                    val isFormValid = fullName.isNotBlank() && parsedAge > 0 && gender != null

                    // Save Changes Button
                    Button(
                        onClick = {
                            if (isSubmitting) return@Button
                            if (!isFormValid) {
                                fullNameError = fullName.isBlank()
                                ageError = parsedAge <= 0
                                genderError = gender == null
                                coroutineScope.launch {
                                    snackbarHostState.showSnackbar(context.getString(R.string.form_error_fix_fields))
                                }
                                coroutineScope.launch {
                                    try {
                                        when {
                                            fullName.isBlank() -> nameRequester.bringIntoView()
                                            parsedAge <= 0 -> ageRequester.bringIntoView()
                                            gender == null -> genderRequester.bringIntoView()
                                        }
                                    } catch (_: Exception) {
                                        when {
                                            fullName.isBlank() -> scrollState.animateScrollTo(150)
                                            parsedAge <= 0 -> scrollState.animateScrollTo(230)
                                            gender == null -> scrollState.animateScrollTo(320)
                                        }
                                    }
                                }
                                return@Button
                            }

                            currentUser?.let { user ->
                                isSubmitting = true
                                val oldPicToDelete = if (!user.profilePicPath.isNullOrBlank() && user.profilePicPath != profilePicPath) {
                                    user.profilePicPath
                                } else null
                                val updatedUser = user.copy(
                                    profilePicPath = profilePicPath,
                                    avatarIcon = avatarIcon,
                                    avatarColor = avatarColor,
                                    fullName = fullName.trim(),
                                    age = parsedAge,
                                    gender = gender!!,
                                    contactNumber = contactNumber.normalizeArabicDigits().trim(),
                                    allergies = allergies.trim().ifBlank { null },
                                    medicalConditions = medicalConditions.trim().ifBlank { null }
                                )
                                // Guard: Wait for DB commit before deleting previous avatar file, showing success Toast, and popping navigation
                                userViewModel.updateUser(
                                    user = updatedUser,
                                    onComplete = {
                                        isSaved = true
                                        if (oldPicToDelete != null) {
                                            coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                                com.example.dosezy.ui.components.deleteOldImage(context, oldPicToDelete)
                                            }
                                        }
                                        android.widget.Toast.makeText(context, updatedSuccessStr, android.widget.Toast.LENGTH_SHORT).show()
                                        if (navController.currentBackStackEntry?.lifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) == true) {
                                            navController.popBackStack()
                                        }
                                    },
                                    onError = { err ->
                                        isSubmitting = false
                                        isSaved = false
                                        android.widget.Toast.makeText(
                                            context,
                                            err.localizedMessage ?: "Failed to save profile",
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                )
                            }
                        },
                        enabled = !isSubmitting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            disabledContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                            disabledContentColor = Color.White.copy(alpha = 0.6f)
                        )
                    ) {
                        Text(
                            text = stringResource(R.string.form_save_changes),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Delete Profile Section
                    if (users.size > 1) {
                        Button(
                            onClick = {
                                showDeleteDialog = true
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        ) {
                            Text(
                                text = stringResource(R.string.profile_delete_btn),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        androidx.compose.material3.Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
                            border = dosezyStrongBorder()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = stringResource(R.string.profile_cannot_delete_only),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
                    Spacer(modifier = Modifier.height(32.dp))
                }
            }
            }
        }
    }

    // Delete Confirmation Dialog
    if (showDeleteDialog) {
        val cannotDeleteMsg = stringResource(R.string.profile_cannot_delete_only)
        var deleteCountdown by remember { mutableStateOf(5) }
        LaunchedEffect(Unit) {
            deleteCountdown = 5
            while (deleteCountdown > 0) {
                kotlinx.coroutines.delay(1000L)
                deleteCountdown--
            }
        }
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            tonalElevation = 0.dp,
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.profile_delete_btn), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) },
            text = { Text(stringResource(R.string.profile_delete_confirm_desc)) },
            confirmButton = {
                Button(
                    onClick = {
                        currentUser?.let { user ->
                            if (users.size > 1) {
                                userViewModel.deleteUser(user)
                                navController.popBackStackSafe()
                            } else {
                                android.widget.Toast.makeText(context, cannotDeleteMsg, android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                        showDeleteDialog = false
                    },
                    enabled = deleteCountdown == 0,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFDC2626),
                        contentColor = Color.White,
                        disabledContainerColor = Color(0xFFDC2626).copy(alpha = 0.4f),
                        disabledContentColor = Color.White.copy(alpha = 0.7f)
                    )
                ) {
                    Text(
                        if (deleteCountdown > 0) {
                            "${stringResource(R.string.profile_delete_btn)} (${deleteCountdown}s)"
                        } else {
                            stringResource(R.string.profile_delete_btn)
                        }
                    )
                }
            },
            dismissButton = {
                Button(
                    onClick = { showDeleteDialog = false },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF6B7280),
                        contentColor = Color.White
                    )
                ) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GenderDropdown(
    selectedGender: Gender?,
    onGenderSelected: (Gender) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    isError: Boolean = false
) {
    // Guard: Intercept back navigation when gender dropdown is expanded so back press closes menu instead of exiting screen (#BUG-PROFILE-BACK-DROPDOWN)
    BackHandler(enabled = expanded) {
        onExpandedChange(false)
    }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = onExpandedChange,
        modifier = modifier
    ) {
        OutlinedTextField(
            value = selectedGender?.getLocalizedName() ?: stringResource(R.string.profile_gender),
            onValueChange = {},
            readOnly = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(),
            label = { Text(stringResource(R.string.profile_gender) + " *") },
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = dosezyFieldUnfocusedBorderColor(isError = isError),
                errorBorderColor = MaterialTheme.colorScheme.error
            ),
            isError = isError
        )

        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            modifier = Modifier.background(MaterialTheme.colorScheme.surface)
        ) {
            Gender.entries.forEach { gender ->
                DropdownMenuItem(
                    text = { Text(gender.getLocalizedName()) },
                    onClick = {
                        onGenderSelected(gender)
                        onExpandedChange(false)
                    },
                    modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                )
            }
        }
    }
}