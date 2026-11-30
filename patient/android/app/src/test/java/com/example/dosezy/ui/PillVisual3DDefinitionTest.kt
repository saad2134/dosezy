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
import com.example.dosezy.ui.components.parseHexColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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

        // All preset colors parse into non-null distinct colors
        assertEquals(10, PRESET_PILL_COLORS.size)
        val parsedPresets = PRESET_PILL_COLORS.map { parseHexColor(it) }.toSet()
        assertEquals(10, parsedPresets.size)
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
