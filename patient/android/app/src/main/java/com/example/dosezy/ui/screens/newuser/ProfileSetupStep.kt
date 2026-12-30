/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.screens.newuser

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.dosezy.R
import com.example.dosezy.data.model.Gender
import com.example.dosezy.data.model.User
import com.example.dosezy.data.model.getLocalizedName
import com.example.dosezy.ui.theme.dosezyFieldUnfocusedBorderColor
import com.example.dosezy.data.model.normalizeArabicDigits
import com.example.dosezy.ui.components.ProfilePicturePicker
import kotlinx.coroutines.launch

data class ProfileValidationResult(
    val isNameValid: Boolean,
    val isAgeValid: Boolean,
    val isGenderValid: Boolean
) {
    val isValid: Boolean get() = isNameValid && isAgeValid && isGenderValid
}

fun validateProfileForm(
    fullName: String,
    ageText: String,
    gender: Gender?
): ProfileValidationResult {
    val parsedAge = ageText.normalizeArabicDigits().toIntOrNull() ?: 0
    return ProfileValidationResult(
        isNameValid = fullName.isNotBlank(),
        isAgeValid = parsedAge > 0,
        isGenderValid = gender != null
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProfileSetupPage(
    onComplete: (User) -> Unit,
    isDefaultUser: Boolean = false,
    existingUser: User? = null,
    showEmbeddedProgress: Boolean = false,
    saveErrorEpoch: Int = 0,
    onValidationChange: (Boolean) -> Unit = {},
    onValidationError: (() -> Unit)? = null,
    setCompleteAction: (() -> Unit) -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    // Guard: Persist onboarding form inputs and draft avatar paths across Activity recreation (#BUG-ONBOARDING-STATE-LOSS)
    var fullName by androidx.compose.runtime.saveable.rememberSaveable(existingUser?.userId) {
        mutableStateOf(existingUser?.fullName ?: "")
    }
    var age by androidx.compose.runtime.saveable.rememberSaveable(existingUser?.userId) {
        mutableStateOf(existingUser?.age?.takeIf { it > 0 }?.toString() ?: "")
    }
    var gender by androidx.compose.runtime.saveable.rememberSaveable(
        existingUser?.userId,
        stateSaver = com.example.dosezy.utils.FormStateSavers.nullableEnumSaver<Gender>()
    ) { mutableStateOf<Gender?>(existingUser?.gender) }
    var contactNumber by androidx.compose.runtime.saveable.rememberSaveable(existingUser?.userId) {
        mutableStateOf(existingUser?.contactNumber ?: "")
    }
    var allergies by androidx.compose.runtime.saveable.rememberSaveable(existingUser?.userId) {
        mutableStateOf(existingUser?.allergies ?: "")
    }
    var medicalConditions by androidx.compose.runtime.saveable.rememberSaveable(existingUser?.userId) {
        mutableStateOf(existingUser?.medicalConditions ?: "")
    }
    var profilePicPath by androidx.compose.runtime.saveable.rememberSaveable(existingUser?.userId) {
        mutableStateOf<String?>(existingUser?.profilePicPath)
    }
    var avatarIcon by androidx.compose.runtime.saveable.rememberSaveable(existingUser?.userId) {
        mutableStateOf<String?>(existingUser?.avatarIcon)
    }
    var avatarColor by androidx.compose.runtime.saveable.rememberSaveable(existingUser?.userId) {
        mutableStateOf<String?>(existingUser?.avatarColor)
    }
    val createdDraftImages = androidx.compose.runtime.saveable.rememberSaveable(saver = com.example.dosezy.utils.FormStateSavers.StringSnapshotListSaver) { androidx.compose.runtime.mutableStateListOf<String>() }
    var isSaved by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showGenderDropdown by remember { mutableStateOf(false) }

    LaunchedEffect(saveErrorEpoch) {
        if (saveErrorEpoch > 0) {
            isSaved = false
        }
    }

    LaunchedEffect(profilePicPath) {
        if (isSaved && profilePicPath != existingUser?.profilePicPath) {
            isSaved = false
        }
    }

    // Validation state
    var showValidationErrors by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val latestExistingUser by androidx.compose.runtime.rememberUpdatedState(existingUser)

    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            // Guard: Skip cleanup across Activity configuration changes so saved avatar drafts survive recreation (#BUG-ONBOARDING-STATE-LOSS)
            if (com.example.dosezy.utils.findActivityOrNull(context)?.isChangingConfigurations == true) return@onDispose
            // Guard: Read latestExistingUser so stepping Step 3 -> Step 4 -> Step 3 -> draft -> Step 2 never uses stale initial null and deletes committed avatar
            val persistedPath = latestExistingUser?.profilePicPath
            val keepPath = if (isSaved) profilePicPath else persistedPath
            createdDraftImages.forEach { draft ->
                if (draft != keepPath && draft != persistedPath) {
                    com.example.dosezy.ui.components.deleteOldImage(context, draft)
                }
            }
        }
    }

    // Guard: Normalize Arabic/Indic numerals before parsing age to prevent onboarding lockouts in Arabic locales
    val parsedAge = age.normalizeArabicDigits().toIntOrNull() ?: 0

    val validation = remember(fullName, age, gender) {
        validateProfileForm(fullName, age, gender)
    }

    val isNameError = showValidationErrors && !validation.isNameValid
    val isAgeError = showValidationErrors && !validation.isAgeValid
    val isGenderError = showValidationErrors && !validation.isGenderValid

    val focusManager = LocalFocusManager.current
    val scrollState = rememberScrollState()
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current

    val nameRequester = remember { BringIntoViewRequester() }
    val ageRequester = remember { BringIntoViewRequester() }
    val genderRequester = remember { BringIntoViewRequester() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                focusManager.clearFocus()
            }
            .verticalScroll(scrollState)
            .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 20.dp)
    ) {
        if (showEmbeddedProgress) {
            // Progress Indicators
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)
            ) {
                ProgressDot(active = false)
                ProgressDot(active = false)
                ProgressDot(active = true)
            }
        }

        // Header
        Text(
            text = stringResource(R.string.setup_profile_title),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )

        Text(
            text = stringResource(R.string.setup_profile_sub),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
        )

        Spacer(modifier = Modifier.height(32.dp))

        // Profile Picture with upload functionality
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth()
        ) {
            ProfilePicturePicker(
                profilePicPath = profilePicPath,
                onProfilePictureSelected = { path ->
                    profilePicPath = path
                },
                onDraftImageCreated = { draftPath ->
                    createdDraftImages.add(draftPath)
                },
                avatarIcon = avatarIcon,
                avatarColor = avatarColor,
                fullName = fullName,
                onAvatarSelected = { icon, colorHex ->
                    avatarIcon = icon
                    avatarColor = colorHex
                },
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(32.dp))

        // Form Fields with validation
        // Name Field
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .bringIntoViewRequester(nameRequester)
        ) {
            OutlinedTextField(
                value = fullName,
                onValueChange = { fullName = it },
                label = { Text(stringResource(R.string.profile_full_name) + " *") },
                placeholder = { Text(stringResource(R.string.profile_name_placeholder)) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = if (isNameError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = dosezyFieldUnfocusedBorderColor(isError = isNameError),
                    errorBorderColor = MaterialTheme.colorScheme.error
                ),
                isError = isNameError,
                supportingText = if (isNameError) {
                    { Text(text = stringResource(R.string.profile_name_required), color = MaterialTheme.colorScheme.error) }
                } else null,
                singleLine = true
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Age and Gender Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Age Field
            Column(
                modifier = Modifier
                    .weight(1f)
                    .bringIntoViewRequester(ageRequester)
            ) {
                OutlinedTextField(
                    value = age,
                    onValueChange = {
                        if (it.all { char -> char.isDigit() } && it.length <= 3) {
                            age = it
                        }
                    },
                    label = { Text(stringResource(R.string.profile_age) + " *") },
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = if (isAgeError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = dosezyFieldUnfocusedBorderColor(isError = isAgeError),
                        errorBorderColor = MaterialTheme.colorScheme.error
                    ),
                    isError = isAgeError,
                    supportingText = if (isAgeError) {
                        { Text(text = stringResource(R.string.profile_age_required), color = MaterialTheme.colorScheme.error) }
                    } else null,
                    singleLine = true
                )
            }

            // Gender Field
            Column(
                modifier = Modifier
                    .weight(1f)
                    .bringIntoViewRequester(genderRequester)
            ) {
                GenderDropdown(
                    selectedGender = gender,
                    onGenderSelected = {
                        gender = it
                    },
                    expanded = showGenderDropdown,
                    onExpandedChange = { showGenderDropdown = it },
                    modifier = Modifier.fillMaxWidth(),
                    isError = isGenderError
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Contact Number Field (Optional)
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
                ),
                singleLine = true
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Allergies Field (Optional)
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

        // Medical Conditions Field (Optional)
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
    }

    // Notify parent about validation state
    LaunchedEffect(validation.isValid) {
        onValidationChange(validation.isValid)
    }

    val completeSetup: () -> Unit = {
        focusManager.clearFocus()
        if (!validation.isValid) {
            showValidationErrors = true
            onValidationError?.invoke()
            coroutineScope.launch {
                try {
                    when {
                        !validation.isNameValid -> nameRequester.bringIntoView()
                        !validation.isAgeValid -> ageRequester.bringIntoView()
                        !validation.isGenderValid -> genderRequester.bringIntoView()
                    }
                } catch (_: Exception) {
                    val targetDp = when {
                        !validation.isNameValid -> 280.dp
                        !validation.isAgeValid || !validation.isGenderValid -> 370.dp
                        else -> 0.dp
                    }
                    val targetPx = with(density) { targetDp.roundToPx() }
                    scrollState.animateScrollTo(targetPx)
                }
            }
        } else {
            isSaved = true
            // Guard: Update saved first profile in-place when revisiting Step 3 instead of creating duplicate profiles (#162)
            val baseUser = existingUser ?: User(
                fullName = fullName.trim(),
                age = parsedAge,
                gender = gender!!,
                contactNumber = contactNumber.normalizeArabicDigits().trim()
            )
            val user = baseUser.copy(
                profilePicPath = profilePicPath,
                avatarIcon = avatarIcon,
                avatarColor = avatarColor,
                fullName = fullName.trim(),
                age = parsedAge,
                gender = gender!!,
                // Guard: Normalize Arabic/Indic numerals in contact phone to maintain consistent ASCII digit storage
                contactNumber = contactNumber.normalizeArabicDigits().trim(),
                allergies = allergies.trim().ifBlank { null },
                medicalConditions = medicalConditions.trim().ifBlank { null },
                isCurrentUser = existingUser?.isCurrentUser ?: isDefaultUser
            )
            onComplete(user)
        }
    }

    // Set the complete action for the bottom bar
    LaunchedEffect(completeSetup) {
        setCompleteAction(completeSetup)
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
    // Guard: Intercept back navigation when gender dropdown is expanded so back press closes menu instead of exiting screen (#BUG-ONBOARDING-BACK-DROPDOWN)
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
            isError = isError,
            supportingText = if (isError) {
                { Text(text = stringResource(R.string.profile_gender_required), color = MaterialTheme.colorScheme.error) }
            } else null,
            singleLine = true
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
