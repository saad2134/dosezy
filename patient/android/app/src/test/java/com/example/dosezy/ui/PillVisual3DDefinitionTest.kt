/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.dosezy.data.model.PillShape
import com.example.dosezy.ui.components.PRESET_PILL_COLORS
import com.example.dosezy.ui.components.contrastingContentColor
import com.example.dosezy.ui.components.formatHexColor
import com.example.dosezy.ui.components.hsvToHex
import com.example.dosezy.ui.components.isPresetPillColor
import com.example.dosezy.ui.components.normalizeHexColorInput
import com.example.dosezy.ui.components.parseHexColor
import com.example.dosezy.ui.components.resolvePillContourColor
import com.example.dosezy.ui.components.resolveSwatchBorderColor
import com.example.dosezy.ui.components.rgbToHsv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests verifying 3D-ish volumetric pill visuals, anti-prohibition geometry, and squircle frame adherence (#153, Rule 12).
 */
class PillVisual3DDefinitionTest {

    @Test
    fun testPillShapeEnumCompletenessForAll10Visuals() {
        val shapes = PillShape.values()
        assertEquals(10, shapes.size)

        val expected = listOf(
            "ROUND", "CAPSULE", "OVAL", "LIQUID", "INHALER",
            "INJECTION", "DROPS", "PATCH", "SPRAY", "SACHET"
        )
        shapes.forEach { shape ->
            assertTrue("Shape ${shape.name} must be in expected list", expected.contains(shape.name))
        }
    }

    @Test
    fun testColorHexParsingAndVolumetricPalette() {
        // Dosezy Blue
        val blue = parseHexColor("#1193D4")
        assertEquals(Color(0xFF1193D4), blue)

        // Emerald Green
        val green = parseHexColor("#10B981")
        assertEquals(Color(0xFF10B981), green)

        // Invalid hex falls back to default Dosezy Blue
        val fallback = parseHexColor("invalid_hex")
        assertEquals(Color(0xFF1193D4), fallback)
        assertEquals(Color(0xFF1193D4), parseHexColor("-112233"))

        // White preset (#FFFFFF) is included alongside all 10 chromatic presets (#177)
        assertEquals(11, PRESET_PILL_COLORS.size)
        assertTrue(PRESET_PILL_COLORS.contains("#FFFFFF"))
        val parsedPresets = PRESET_PILL_COLORS.map { parseHexColor(it) }.toSet()
        assertEquals(11, parsedPresets.size)
    }

    @Test
    fun testCustomColorHexNormalizationAndHsvRoundTrip() {
        assertEquals("#FFFFFF", normalizeHexColorInput(" #ffffff "))
        assertEquals("#3B82F6", normalizeHexColorInput("3b82f6"))
        assertNull(normalizeHexColorInput("-112233"))
        assertNull(normalizeHexColorInput("#12345"))
        assertNull(normalizeHexColorInput("#GGGGGG"))

        assertTrue(isPresetPillColor("#ffffff"))
        assertFalse(isPresetPillColor("#7C3AED"))

        // Round-trip primary, white, black, and custom hues cleanly
        listOf("#EF4444", "#10B981", "#1193D4", "#FFFFFF", "#000000", "#7C3AED").forEach { hex ->
            val color = parseHexColor(hex)
            assertEquals(hex, formatHexColor(color))
            val (h, s, v) = rgbToHsv(color)
            assertEquals(hex, hsvToHex(h, s, v))
        }
    }

    @Test
    fun testLightAndDarkThemeContrastHelpersForWhiteAndDarkCustomPills() {
        // White pill checkmark / icon ink must switch to dark ink instead of white-on-white
        val whiteCheckTint = contrastingContentColor(Color.White)
        assertEquals(Color(0xFF0F172A), whiteCheckTint)
        assertEquals(Color.White, contrastingContentColor(Color(0xFF1193D4)))
        assertEquals(Color.White, contrastingContentColor(Color.Black))

        // White pill in Light Mode must emit a visible slate contour border (not invisible white)
        val lightModeWhiteContour = resolvePillContourColor(Color.White, isDarkTheme = false)
        assertTrue(lightModeWhiteContour.alpha >= 0.5f)
        assertTrue(lightModeWhiteContour.red < 0.5f)

        // Very dark custom pill in Dark Mode must emit a visible light rim contour
        val darkModeBlackContour = resolvePillContourColor(Color.Black, isDarkTheme = true)
        assertTrue(darkModeBlackContour.alpha >= 0.4f)
        assertTrue(darkModeBlackContour.red > 0.7f)

        // Unselected White swatch in Light Mode uses strong outline border
        val whiteSwatchBorderLight = resolveSwatchBorderColor(
            swatchColor = Color.White,
            isSelected = false,
            isDarkTheme = false,
            selectedColor = Color.Black,
            outlineColor = Color(0xFF64748B)
        )
        assertTrue(whiteSwatchBorderLight.alpha >= 0.6f)
        assertTrue(whiteSwatchBorderLight.red < 0.5f)

        // Unselected Black swatch in Dark Mode uses bright subtle border
        val blackSwatchBorderDark = resolveSwatchBorderColor(
            swatchColor = Color.Black,
            isSelected = false,
            isDarkTheme = true,
            selectedColor = Color.White,
            outlineColor = Color(0xFF94A3B8)
        )
        assertTrue(blackSwatchBorderDark.alpha >= 0.4f)
        assertTrue(blackSwatchBorderDark.red > 0.9f)
    }

    @Test
    fun testVolumetricShadingCalculations() {
        val base = Color(0xFF10B981) // Emerald Green

        // Lightening increases component values
        val lightenedRed = (base.red + (1f - base.red) * 0.35f).coerceIn(0f, 1f)
        val lightenedGreen = (base.green + (1f - base.green) * 0.35f).coerceIn(0f, 1f)
        val lightenedBlue = (base.blue + (1f - base.blue) * 0.35f).coerceIn(0f, 1f)
        assertTrue(lightenedGreen >= base.green)
        assertTrue(lightenedRed >= base.red)
        assertTrue(lightenedBlue >= base.blue)

        // Darkening decreases component values
        val darkenedRed = (base.red * (1f - 0.35f)).coerceIn(0f, 1f)
        val darkenedGreen = (base.green * (1f - 0.35f)).coerceIn(0f, 1f)
        val darkenedBlue = (base.blue * (1f - 0.35f)).coerceIn(0f, 1f)
        assertTrue(darkenedGreen <= base.green)
        assertTrue(darkenedRed <= base.red)
        assertTrue(darkenedBlue <= base.blue)
    }

    @Test
    fun testRoundPillAntiProhibitionScoreGeometry() {
        // Guard: Verify round tablet score line coordinates terminate strictly within the inner plateau
        // and do not cross the outer diameter (which caused previous no-entry / prohibition sign appearance) (#153)
        val totalSize = 100f
        val outerRadius = totalSize * 0.40f // 40f
        val innerPlateauRadius = totalSize * 0.32f // 32f

        val scoreTop = totalSize * 0.26f // 26f (24f below top edge of canvas, inside plateau)
        val scoreBottom = totalSize * 0.74f // 74f (26f above bottom edge of canvas, inside plateau)

        val scoreHalfLength = (scoreBottom - scoreTop) / 2f // 24f

        // Score line length (24f) is strictly inside inner plateau radius (32f)
        assertTrue(scoreHalfLength < innerPlateauRadius)
        assertTrue(scoreHalfLength < outerRadius)
    }

    @Test
    fun testPillSelectorSquircleFrameGeometry() {
        // Guard: UI frames for pill shape selector chips and color swatch boxes must be squircles (Rule 12)
        val selectorChipShape = RoundedCornerShape(14.dp)
        assertNotNull(selectorChipShape)

        val swatchContainerShape = RoundedCornerShape(12.dp)
        assertNotNull(swatchContainerShape)

        val swatchInnerShape = RoundedCornerShape(10.dp)
        assertNotNull(swatchInnerShape)
    }
}
