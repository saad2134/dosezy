/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy

import com.example.dosezy.data.model.Gender
import com.example.dosezy.ui.screens.OnboardingSkipAction
import com.example.dosezy.ui.screens.newuser.validateProfileForm
import com.example.dosezy.ui.screens.resolveOnboardingSkipAction
import com.example.dosezy.ui.screens.resolveOnboardingTotalSteps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileFormValidationTest {

    @Test
    fun testValidateProfileForm_validInputs_returnsValid() {
        val result = validateProfileForm(
            fullName = "John Doe",
            ageText = "35",
            gender = Gender.MALE
        )
        assertTrue("Complete profile form must be valid", result.isValid)
        assertTrue("Name must be valid", result.isNameValid)
        assertTrue("Age must be valid", result.isAgeValid)
        assertTrue("Gender must be valid", result.isGenderValid)
    }

    @Test
    fun testValidateProfileForm_blankName_returnsInvalidName() {
        val result = validateProfileForm(
            fullName = "   ",
            ageText = "25",
            gender = Gender.FEMALE
        )
        assertFalse("Blank name must invalidate form", result.isValid)
        assertFalse("Name should be marked invalid", result.isNameValid)
        assertTrue("Age should remain valid", result.isAgeValid)
        assertTrue("Gender should remain valid", result.isGenderValid)
    }

    @Test
    fun testValidateProfileForm_invalidAge_returnsInvalidAge() {
        val zeroAgeResult = validateProfileForm(
            fullName = "Jane Doe",
            ageText = "0",
            gender = Gender.FEMALE
        )
        assertFalse("Age of 0 must be invalid", zeroAgeResult.isValid)
        assertFalse("Age should be marked invalid", zeroAgeResult.isAgeValid)

        val blankAgeResult = validateProfileForm(
            fullName = "Jane Doe",
            ageText = "",
            gender = Gender.FEMALE
        )
        assertFalse("Blank age must be invalid", blankAgeResult.isValid)
        assertFalse("Age should be marked invalid", blankAgeResult.isAgeValid)
    }

    @Test
    fun testValidateProfileForm_arabicDigitsInAge_parsesAccurately() {
        // Arabic-Indic numeral for 28: ٢٨
        val result = validateProfileForm(
            fullName = "Ahmed",
            ageText = "٢٨",
            gender = Gender.MALE
        )
        assertTrue("Arabic-Indic digits must parse cleanly and mark form valid", result.isValid)
        assertTrue("Age must be valid", result.isAgeValid)
    }

    @Test
    fun testValidateProfileForm_nullGender_returnsInvalidGender() {
        val result = validateProfileForm(
            fullName = "Alex",
            ageText = "40",
            gender = null
        )
        assertFalse("Null gender must invalidate form", result.isValid)
        assertFalse("Gender should be marked invalid", result.isGenderValid)
        assertTrue("Name should remain valid", result.isNameValid)
        assertTrue("Age should remain valid", result.isAgeValid)
    }

    @Test
    fun testValidateProfileForm_allFieldsEmpty_returnsAllInvalid() {
        val result = validateProfileForm(
            fullName = "",
            ageText = "",
            gender = null
        )
        assertFalse("Empty profile form must be invalid", result.isValid)
        assertFalse("Name should be invalid", result.isNameValid)
        assertFalse("Age should be invalid", result.isAgeValid)
        assertFalse("Gender should be invalid", result.isGenderValid)
    }

    @Test
    fun testGuidedOnboardingStepCount_andSkipActionRouting() {
        assertEquals(6, resolveOnboardingTotalSteps(isCreatingNewProfile = false))
        assertEquals(3, resolveOnboardingTotalSteps(isCreatingNewProfile = true))

        // Secondary profile creation never uses Skip button (uses Cancel on frame 1)
        assertEquals(
            OnboardingSkipAction.NONE,
            resolveOnboardingSkipAction(currentFrame = 1, isCreatingNewProfile = true, hasSavedUser = true)
        )

        // Initial intro steps jump directly to Profile Creation when no user exists yet
        assertEquals(
            OnboardingSkipAction.JUMP_TO_PROFILE,
            resolveOnboardingSkipAction(currentFrame = 1, isCreatingNewProfile = false, hasSavedUser = false)
        )
        assertEquals(
            OnboardingSkipAction.JUMP_TO_PROFILE,
            resolveOnboardingSkipAction(currentFrame = 2, isCreatingNewProfile = false, hasSavedUser = false)
        )

        // Frame 3 requires creating a profile before entering the app
        assertEquals(
            OnboardingSkipAction.NONE,
            resolveOnboardingSkipAction(currentFrame = 3, isCreatingNewProfile = false, hasSavedUser = false)
        )

        // Post-profile guided setup steps (4..6) skip straight to Home
        for (frame in 4..6) {
            assertEquals(
                OnboardingSkipAction.COMPLETE_ONBOARDING,
                resolveOnboardingSkipAction(currentFrame = frame, isCreatingNewProfile = false, hasSavedUser = true)
            )
        }
    }
}

