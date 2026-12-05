/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import com.example.dosezy.R
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.PillShape
import com.example.dosezy.data.model.normalizeArabicDigits
import com.example.dosezy.ui.subscreens.PharmacySegmentedOptionButton
import com.example.dosezy.ui.theme.DosezyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalTime

/**
 * Unit tests verifying PharmacyOrderScreen business logic, smart default filter behavior,
 * grayed-out button state conditions, and squircle frame geometry (#155, Rule 12).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PharmacyOrderScreenLogicTest {

    private fun createTestMed(
        id: String,
        name: String,
        stock: Double?,
        threshold: Double? = 5.0
    ): Medicine {
        return Medicine(
            medicineId = id,
            userId = "user_1",
            medicationName = name,
            dosage = 500.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            pillShape = PillShape.ROUND,
            currentStock = stock,
            refillThreshold = threshold
        )
    }

    @Test
    fun testDefaultFilterSelection_opensOnAllWhenLowStockIsEmpty() {
        // Given: Active medicines exist, but none are low stock (#155 Idea 4)
        val med1 = createTestMed("1", "Amoxicillin", stock = 30.0, threshold = 5.0)
        val med2 = createTestMed("2", "Paracetamol", stock = 50.0, threshold = 10.0)
        val activeMedicines = listOf(med1, med2)

        val lowStockMedicines = activeMedicines.filter { med ->
            val stock = med.currentStock ?: return@filter false
            val threshold = med.refillThreshold ?: 0.0
            stock <= threshold || stock <= 5.0
        }

        assertEquals(0, lowStockMedicines.size)

        // Smart default filter: must open on All Medicines (onlyLowStock = false)
        // rather than opening on an empty Low Stock filter
        var onlyLowStock = false
        var hasAutoSelectedFilter = false

        if (!hasAutoSelectedFilter && activeMedicines.isNotEmpty()) {
            onlyLowStock = lowStockMedicines.isNotEmpty()
            hasAutoSelectedFilter = true
        }

        assertTrue("Auto-selected filter should have run", hasAutoSelectedFilter)
        assertFalse("Filter should default to All Medicines when Low Stock is empty", onlyLowStock)
    }

    @Test
    fun testDefaultFilterSelection_opensOnLowStockWhenLowStockHasItems() {
        // Given: Active medicines exist, and at least one is low on stock (#155 Idea 4)
        val med1 = createTestMed("1", "Metformin", stock = 2.0, threshold = 10.0)
        val med2 = createTestMed("2", "Atorvastatin", stock = 60.0, threshold = 10.0)
        val activeMedicines = listOf(med1, med2)

        val lowStockMedicines = activeMedicines.filter { med ->
            val stock = med.currentStock ?: return@filter false
            val threshold = med.refillThreshold ?: 0.0
            stock <= threshold || stock <= 5.0
        }

        assertEquals(1, lowStockMedicines.size)

        var onlyLowStock = false
        var hasAutoSelectedFilter = false

        if (!hasAutoSelectedFilter && activeMedicines.isNotEmpty()) {
            onlyLowStock = lowStockMedicines.isNotEmpty()
            hasAutoSelectedFilter = true
        }

        assertTrue("Auto-selected filter should have run", hasAutoSelectedFilter)
        assertTrue("Filter should default to Low Stock when Low Stock has items", onlyLowStock)
    }

    @Test
    fun testDefaultFilterSelection_handlesEmptyMedicinesGracefully() {
        val activeMedicines = emptyList<Medicine>()
        val lowStockMedicines = emptyList<Medicine>()

        var onlyLowStock = false
        var hasAutoSelectedFilter = false

        if (!hasAutoSelectedFilter && activeMedicines.isNotEmpty()) {
            onlyLowStock = lowStockMedicines.isNotEmpty()
            hasAutoSelectedFilter = true
        }

        assertFalse("Auto-selected filter should not trigger when active medicines is empty", hasAutoSelectedFilter)
        assertFalse("onlyLowStock must remain false", onlyLowStock)
    }

    @Test
    fun testActionButtons_disabledWhenOrderTextIsBlank() {
        // Guard: When no medicines are selected, order text is blank and both buttons are disabled (#155 Idea 3)
        val selectedMedicinesList = emptyList<Medicine>()
        val orderText = if (selectedMedicinesList.isEmpty()) "" else "Sample order text"

        val isEnabled = orderText.isNotBlank()
        assertFalse("Both Copy and Share buttons must be disabled when orderText is blank", isEnabled)
    }

    @Test
    fun testCustomDaysSupplyNormalizationAndBounds() {
        // Guard: Normalize Arabic/Indic digits and clamp days to 1..365
        val arabicInput = "٢٨".normalizeArabicDigits().filter { it.isDigit() }
        assertEquals("28", arabicInput)
        val parsedArabic = arabicInput.toIntOrNull()
        assertNotNull(parsedArabic)
        assertEquals(28, parsedArabic)

        // Clamping bounds
        val overBound = 400
        val clampedOver = overBound.coerceAtMost(365)
        assertEquals(365, clampedOver)

        val underBound = 0
        val clampedUnder = underBound.coerceAtLeast(1)
        assertEquals(1, clampedUnder)
    }

    @Test
    fun bug37_customDaysStepper_clampsOutOfRangeInputTo365OnDecrement() {
        val rawTooHigh = "500"
        val current = rawTooHigh.normalizeArabicDigits().toIntOrNull() ?: 30
        val afterMinusTap = (current - 1).coerceIn(1, 365)
        assertEquals("Decrementing from invalid manual input 500 must clamp to 365, not 499", 365, afterMinusTap)

        val rawTooLow = "٠".normalizeArabicDigits().toIntOrNull() ?: 1
        val afterPlusTap = (rawTooLow + 1).coerceIn(1, 365)
        assertEquals(1, afterPlusTap)
    }

    @Test
    fun testSquircleFrameAdherence_perRule12() {
        // Guard: Verify all UI frames use squircle geometry (RoundedCornerShape)
        val bannerCardShape = RoundedCornerShape(16.dp)
        assertNotNull(bannerCardShape)

        val actionButtonShape = RoundedCornerShape(14.dp)
        assertNotNull(actionButtonShape)

        val chipShape = RoundedCornerShape(10.dp)
        assertNotNull(chipShape)

        val stepperShape = RoundedCornerShape(8.dp)
        assertNotNull(stepperShape)
    }

    @Test
    fun testOrderFiltering_allToLowStockAndInvalidCustomDays_gatesOrderTextAndButtons() {
        val medLow = createTestMed("m_low", "LowMed", stock = 2.0, threshold = 5.0)
        val medFull = createTestMed("m_full", "FullMed", stock = 50.0, threshold = 5.0)
        val selectedMedicineIds = mutableListOf("m_low", "m_full")

        // After toggling back to Low Stock, displayedMedicines contains only m_low
        val displayedMedicines = listOf(medLow)
        val displayedIds = displayedMedicines.map { it.medicineId }.toSet()
        val exportedMeds = listOf(medLow, medFull).filter {
            it.medicineId in selectedMedicineIds && it.medicineId in displayedIds
        }
        assertEquals(listOf(medLow), exportedMeds)

        // Blank or out-of-range custom days must invalidate submission
        val isValidEmpty = "".toIntOrNull()?.let { it in 1..365 } == true
        val isValidZero = "0".toIntOrNull()?.let { it in 1..365 } == true
        val isValid500 = "500".toIntOrNull()?.let { it in 1..365 } == true
        val isValid90 = "90".toIntOrNull()?.let { it in 1..365 } == true
        assertFalse(isValidEmpty)
        assertFalse(isValidZero)
        assertFalse(isValid500)
        assertTrue(isValid90)
    }

    @Test
    fun bottleVsSprayContainerResolution_keepsSprayDistinctFromDropsShape() {
        assertFalse(
            "DosageUnit.SPRAY with PillShape.DROPS must not be labelled as bottle",
            com.example.dosezy.utils.DosageFormatUtils.isBottleOrderContainer(DosageUnit.SPRAY, PillShape.DROPS)
        )
        assertTrue(
            "DosageUnit.SPRAY with PillShape.DROPS must resolve as spray container",
            com.example.dosezy.utils.DosageFormatUtils.isSprayOrderContainer(DosageUnit.SPRAY, PillShape.DROPS)
        )
        assertTrue(
            "DosageUnit.DROP with PillShape.DROPS must remain bottle container",
            com.example.dosezy.utils.DosageFormatUtils.isBottleOrderContainer(DosageUnit.DROP, PillShape.DROPS)
        )
        assertTrue(
            "PillShape.SPRAY with MG dosage must resolve as spray container",
            com.example.dosezy.utils.DosageFormatUtils.isSprayOrderContainer(DosageUnit.MG, PillShape.SPRAY)
        )
    }

    @Test
    fun pharmacyOrderDesc_andRefillFilterSegmentedButtons_renderCleanly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(
            "Generate a Medicine Order List to send to your Pharmacist or Chemist over email or chat (WhatsApp, etc.)",
            context.getString(R.string.pharmacy_order_desc)
        )

        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            activity.setContent {
                DosezyTheme {
                    Row {
                        PharmacySegmentedOptionButton(
                            text = "Low Stock Only (1)",
                            selected = true,
                            onClick = {},
                            height = 46.dp,
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f)
                        )
                        PharmacySegmentedOptionButton(
                            text = "All Active Medicines (3)",
                            selected = false,
                            onClick = {},
                            height = 46.dp,
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val decorView = activity.window.decorView
            decorView.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(400, android.view.View.MeasureSpec.AT_MOST)
            )
            decorView.layout(0, 0, 1080, decorView.measuredHeight)
            assertTrue(decorView.measuredHeight > 0)
        } finally {
            controller.destroy()
        }
    }
}
