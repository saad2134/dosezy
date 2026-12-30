/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.components

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.data.model.PillShape
import com.example.dosezy.data.model.getLocalizedName
import com.example.dosezy.ui.theme.LocalStrongBorders
import com.example.dosezy.ui.theme.dosezyFieldUnfocusedBorderColor
import com.example.dosezy.ui.theme.dosezyStrongBorder
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val PILL_COLOR_PREFS = "dosezy_pill_color_prefs"
private const val KEY_LAST_CUSTOM_COLOR = "last_custom_pill_color"

val PRESET_PILL_COLORS = listOf(
    "#1193D4", // Dosezy Blue
    "#FFFFFF", // White (#177)
    "#10B981", // Emerald Green
    "#EF4444", // Red
    "#F59E0B", // Amber / Orange
    "#8B5CF6", // Purple
    "#EC4899", // Pink
    "#06B6D4", // Cyan
    "#64748B", // Slate Gray
    "#F97316", // Bright Orange
    "#14B8A6"  // Teal
)

fun parseHexColor(hex: String, defaultColor: Color = Color(0xFF1193D4)): Color {
    return try {
        val clean = hex.trim().removePrefix("#")
        if (clean.isEmpty() || !clean.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            return defaultColor
        }
        val colorInt = clean.toLong(16)
        if (clean.length == 6) {
            Color(colorInt or 0x00000000FF000000)
        } else if (clean.length == 8) {
            Color(colorInt)
        } else {
            defaultColor
        }
    } catch (_: Exception) {
        defaultColor
    }
}

/**
 * Validates and normalizes a 6-digit hex color input into "#RRGGBB" uppercase form, or returns null.
 */
fun normalizeHexColorInput(input: String): String? {
    val clean = input.trim().removePrefix("#")
    if (clean.length != 6 || !clean.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
        return null
    }
    return "#" + clean.uppercase(Locale.ROOT)
}

fun formatHexColor(color: Color): String {
    val r = (color.red * 255f).roundToInt().coerceIn(0, 255)
    val g = (color.green * 255f).roundToInt().coerceIn(0, 255)
    val b = (color.blue * 255f).roundToInt().coerceIn(0, 255)
    return String.format(Locale.ROOT, "#%02X%02X%02X", r, g, b)
}

fun rgbToHsv(color: Color): Triple<Float, Float, Float> {
    val r = color.red.coerceIn(0f, 1f)
    val g = color.green.coerceIn(0f, 1f)
    val b = color.blue.coerceIn(0f, 1f)
    val maxVal = max(r, max(g, b))
    val minVal = min(r, min(g, b))
    val delta = maxVal - minVal

    val hue = when {
        delta <= 1e-6f -> 0f
        maxVal == r -> 60f * (((g - b) / delta) % 6f)
        maxVal == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }.let { if (it < 0f) it + 360f else it }

    val saturation = if (maxVal <= 1e-6f) 0f else delta / maxVal
    return Triple(hue.coerceIn(0f, 360f), saturation.coerceIn(0f, 1f), maxVal.coerceIn(0f, 1f))
}

fun hsvToHex(hue: Float, saturation: Float, value: Float): String {
    val color = Color.hsv(
        hue = hue.coerceIn(0f, 360f).let { if (it >= 360f) 0f else it },
        saturation = saturation.coerceIn(0f, 1f),
        value = value.coerceIn(0f, 1f)
    )
    return formatHexColor(color)
}

fun isPresetPillColor(hex: String): Boolean {
    val normalized = normalizeHexColorInput(hex) ?: hex.trim()
    return PRESET_PILL_COLORS.any { it.equals(normalized, ignoreCase = true) }
}

/**
 * Returns high-contrast icon or checkmark ink for filled color swatches and badges.
 */
fun contrastingContentColor(background: Color): Color {
    return if (background.luminance() > 0.52f) Color(0xFF0F172A) else Color.White
}

/**
 * Guard: Ensures white, pastel, and dark custom pills never blend into light or dark theme backgrounds (#177).
 */
fun resolvePillContourColor(pillColor: Color, isDarkTheme: Boolean): Color {
    val lum = pillColor.luminance()
    return if (!isDarkTheme) {
        if (lum > 0.72f) {
            Color(0xFF64748B).copy(alpha = 0.65f)
        } else {
            Color(0xFF0F172A).copy(alpha = 0.16f)
        }
    } else {
        when {
            lum < 0.14f -> Color(0xFFCBD5E1).copy(alpha = 0.50f)
            lum > 0.72f -> Color(0xFF94A3B8).copy(alpha = 0.40f)
            else -> Color.White.copy(alpha = 0.14f)
        }
    }
}

/**
 * Guard: Preserves visible swatch outlines for white pills in Light mode and very dark custom pills in Dark mode (#177).
 */
fun resolveSwatchBorderColor(
    swatchColor: Color,
    isSelected: Boolean,
    isDarkTheme: Boolean,
    selectedColor: Color,
    outlineColor: Color
): Color {
    if (isSelected) return selectedColor
    val lum = swatchColor.luminance()
    return when {
        !isDarkTheme && lum > 0.75f -> outlineColor.copy(alpha = 0.65f)
        isDarkTheme && lum < 0.14f -> Color.White.copy(alpha = 0.45f)
        else -> outlineColor.copy(alpha = 0.28f)
    }
}

fun loadLastCustomPillColor(context: Context): String? {
    val prefs = context.getSharedPreferences(PILL_COLOR_PREFS, Context.MODE_PRIVATE)
    return prefs.getString(KEY_LAST_CUSTOM_COLOR, null)?.let(::normalizeHexColorInput)
}

fun saveLastCustomPillColor(context: Context, hex: String) {
    val normalized = normalizeHexColorInput(hex) ?: return
    context.getSharedPreferences(PILL_COLOR_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY_LAST_CUSTOM_COLOR, normalized)
        .apply()
}

/**
 * Lighting helpers to create volumetric 3D highlights and shadows (#153).
 */
private fun Color.lighten(factor: Float = 0.35f): Color {
    return Color(
        red = (red + (1f - red) * factor).coerceIn(0f, 1f),
        green = (green + (1f - green) * factor).coerceIn(0f, 1f),
        blue = (blue + (1f - blue) * factor).coerceIn(0f, 1f),
        alpha = alpha
    )
}

private fun Color.darken(factor: Float = 0.35f): Color {
    return Color(
        red = (red * (1f - factor)).coerceIn(0f, 1f),
        green = (green * (1f - factor)).coerceIn(0f, 1f),
        blue = (blue * (1f - factor)).coerceIn(0f, 1f),
        alpha = alpha
    )
}

/**
 * Renders defined, volumetric 3D-styled preset medicine visuals (#153).
 *
 * Guard: Scored tablets use vertical/horizontal debossed score lines terminating within the tablet face
 * rather than diagonal slashes, avoiding any resemblance to prohibition or no-entry signs.
 */
@Composable
fun PillShapeVisual(
    shape: PillShape,
    colorHex: String,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp
) {
    val pillColor = parseHexColor(colorHex)
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val contourColor = resolvePillContourColor(pillColor, isDarkTheme)
    val pillLuminance = pillColor.luminance()
    val isVeryLightPill = pillLuminance > 0.72f
    val isVeryDarkPill = pillLuminance < 0.14f
    val detailAccentColor = if (isVeryLightPill) Color(0xFF475569) else pillColor

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height

            when (shape) {
                PillShape.ROUND -> {
                    // 1. Ambient drop shadow (physical depth and floating elevation)
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.12f),
                        radius = w * 0.40f,
                        center = Offset(w * 0.50f, h * 0.54f)
                    )

                    // 2. Outer Chamfer / Beveled Rim (directional lighting from top-left to bottom-right)
                    val bevelBrush = Brush.linearGradient(
                        colors = listOf(pillColor.lighten(0.38f), pillColor.darken(0.30f)),
                        start = Offset(w * 0.15f, h * 0.15f),
                        end = Offset(w * 0.85f, h * 0.85f)
                    )
                    drawCircle(
                        brush = bevelBrush,
                        radius = w * 0.40f,
                        center = center
                    )

                    // 3. Inner Convex Face (spherical volume plateau with soft radial specular glow)
                    val innerRadius = w * 0.32f
                    val faceBrush = Brush.radialGradient(
                        colors = listOf(pillColor.lighten(0.28f), pillColor, pillColor.darken(0.18f)),
                        center = Offset(w * 0.42f, h * 0.42f),
                        radius = innerRadius * 1.3f
                    )
                    drawCircle(
                        brush = faceBrush,
                        radius = innerRadius,
                        center = center
                    )

                    // Guard: Theme-aware outer contour so white tablets on Light backgrounds and dark tablets on Dark backgrounds stay crisp (#177)
                    drawCircle(
                        color = contourColor,
                        radius = w * 0.40f,
                        center = center,
                        style = Stroke(width = w * 0.025f)
                    )

                    // 4. Debossed Pharmaceutical Score Line (vertical groove inside plateau; no prohibition sign)
                    val scoreTop = h * 0.26f
                    val scoreBottom = h * 0.74f
                    // Shadow groove
                    drawLine(
                        color = if (isVeryDarkPill) Color.Black.copy(alpha = 0.85f) else pillColor.darken(0.45f),
                        start = Offset(w * 0.49f, scoreTop),
                        end = Offset(w * 0.49f, scoreBottom),
                        strokeWidth = w * 0.045f
                    )
                    // Highlight bevel edge
                    drawLine(
                        color = if (isVeryDarkPill) Color.White.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.60f),
                        start = Offset(w * 0.525f, scoreTop),
                        end = Offset(w * 0.525f, scoreBottom),
                        strokeWidth = w * 0.025f
                    )

                    // 5. Specular Gloss Arc on Upper-Left Rim (glossy coated tablet finish)
                    drawArc(
                        color = Color.White.copy(alpha = if (isVeryDarkPill) 0.35f else 0.50f),
                        startAngle = 195f,
                        sweepAngle = 70f,
                        useCenter = false,
                        topLeft = Offset(w * 0.14f, h * 0.14f),
                        size = Size(w * 0.72f, h * 0.72f),
                        style = Stroke(width = w * 0.035f)
                    )
                }

                PillShape.CAPSULE -> {
                    rotate(degrees = -45f) {
                        val capsuleWidth = w * 0.80f
                        val capsuleHeight = h * 0.44f
                        val left = (w - capsuleWidth) / 2f
                        val top = (h - capsuleHeight) / 2f
                        val radius = capsuleHeight / 2f

                        // 1. Bottom shadow
                        val shadowRect = RoundRect(
                            rect = Rect(Offset(left, top + h * 0.04f), Size(capsuleWidth, capsuleHeight)),
                            cornerRadius = CornerRadius(radius, radius)
                        )
                        drawPath(Path().apply { addRoundRect(shadowRect) }, color = Color.Black.copy(alpha = 0.12f))

                        // 2. Base capsule shape
                        val capsulePath = Path().apply {
                            addRoundRect(
                                RoundRect(
                                    rect = Rect(Offset(left, top), Size(capsuleWidth, capsuleHeight)),
                                    cornerRadius = CornerRadius(radius, radius)
                                )
                            )
                        }

                        // Left half (Body): Cylindrical gradient
                        val bodyBrush = Brush.linearGradient(
                            colors = listOf(pillColor.lighten(0.35f), pillColor, pillColor.darken(0.25f)),
                            start = Offset(left, top),
                            end = Offset(left, top + capsuleHeight)
                        )
                        drawPath(path = capsulePath, brush = bodyBrush)

                        // Right half (Cap): Distinct rich cap with overlapping ring band
                        val capBrush = Brush.linearGradient(
                            colors = listOf(pillColor.darken(0.10f).lighten(0.30f), pillColor.darken(0.20f), pillColor.darken(0.40f)),
                            start = Offset(w * 0.50f, top),
                            end = Offset(w * 0.50f, top + capsuleHeight)
                        )
                        clipPath(capsulePath) {
                            drawRect(
                                brush = capBrush,
                                topLeft = Offset(w * 0.50f, top),
                                size = Size(capsuleWidth * 0.50f + left, capsuleHeight)
                            )
                        }

                        // Overlapping ring band where the cap fits over the body
                        drawLine(
                            color = Color.Black.copy(alpha = 0.25f),
                            start = Offset(w * 0.49f, top),
                            end = Offset(w * 0.49f, top + capsuleHeight),
                            strokeWidth = w * 0.035f
                        )
                        drawLine(
                            color = Color.White.copy(alpha = 0.70f),
                            start = Offset(w * 0.51f, top),
                            end = Offset(w * 0.51f, top + capsuleHeight),
                            strokeWidth = w * 0.025f
                        )

                        // 3. Longitudinal Gelatin Gloss Strip along the upper ridge
                        val glossPath = Path().apply {
                            addRoundRect(
                                RoundRect(
                                    rect = Rect(Offset(left + radius * 0.4f, top + capsuleHeight * 0.15f), Size(capsuleWidth - radius * 0.8f, capsuleHeight * 0.22f)),
                                    cornerRadius = CornerRadius(capsuleHeight * 0.11f, capsuleHeight * 0.11f)
                                )
                            )
                        }
                        drawPath(glossPath, color = Color.White.copy(alpha = if (isVeryDarkPill) 0.30f else 0.50f))

                        // 4. Catchlight on left rounded tip
                        drawCircle(
                            color = Color.White.copy(alpha = if (isVeryDarkPill) 0.40f else 0.65f),
                            radius = w * 0.035f,
                            center = Offset(left + radius * 0.65f, top + radius * 0.65f)
                        )

                        // Guard: Theme-aware outer capsule contour
                        drawPath(path = capsulePath, color = contourColor, style = Stroke(width = w * 0.025f))
                    }
                }

                PillShape.OVAL -> {
                    rotate(degrees = -45f) {
                        // Bottom shadow
                        drawOval(
                            color = Color.Black.copy(alpha = 0.12f),
                            topLeft = Offset(w * 0.12f, h * 0.28f),
                            size = Size(w * 0.76f, h * 0.50f)
                        )
                        // Beveled chamfer rim
                        val ovalBevelBrush = Brush.linearGradient(
                            colors = listOf(pillColor.lighten(0.38f), pillColor.darken(0.30f)),
                            start = Offset(w * 0.12f, h * 0.24f),
                            end = Offset(w * 0.88f, h * 0.74f)
                        )
                        drawOval(
                            brush = ovalBevelBrush,
                            topLeft = Offset(w * 0.12f, h * 0.24f),
                            size = Size(w * 0.76f, h * 0.50f)
                        )
                        // Inner convex plateau
                        val innerOvalBrush = Brush.radialGradient(
                            colors = listOf(pillColor.lighten(0.28f), pillColor, pillColor.darken(0.18f)),
                            center = Offset(w * 0.44f, h * 0.44f),
                            radius = w * 0.42f
                        )
                        drawOval(
                            brush = innerOvalBrush,
                            topLeft = Offset(w * 0.18f, h * 0.29f),
                            size = Size(w * 0.64f, h * 0.40f)
                        )
                        // Guard: Theme-aware oval contour
                        drawOval(
                            color = contourColor,
                            topLeft = Offset(w * 0.12f, h * 0.24f),
                            size = Size(w * 0.76f, h * 0.50f),
                            style = Stroke(width = w * 0.025f)
                        )
                        // Debossed vertical score line (within inner plateau)
                        drawLine(
                            color = if (isVeryDarkPill) Color.Black.copy(alpha = 0.85f) else pillColor.darken(0.45f),
                            start = Offset(w * 0.49f, h * 0.32f),
                            end = Offset(w * 0.49f, h * 0.66f),
                            strokeWidth = w * 0.045f
                        )
                        drawLine(
                            color = if (isVeryDarkPill) Color.White.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.60f),
                            start = Offset(w * 0.525f, h * 0.32f),
                            end = Offset(w * 0.525f, h * 0.66f),
                            strokeWidth = w * 0.025f
                        )
                        // Specular catchlight arc on upper rim
                        drawArc(
                            color = Color.White.copy(alpha = if (isVeryDarkPill) 0.35f else 0.50f),
                            startAngle = 195f,
                            sweepAngle = 70f,
                            useCenter = false,
                            topLeft = Offset(w * 0.14f, h * 0.26f),
                            size = Size(w * 0.72f, h * 0.46f),
                            style = Stroke(width = w * 0.035f)
                        )
                    }
                }

                PillShape.LIQUID -> {
                    // Bottom contact shadow
                    drawOval(
                        color = Color.Black.copy(alpha = 0.14f),
                        topLeft = Offset(w * 0.22f, h * 0.84f),
                        size = Size(w * 0.56f, h * 0.10f)
                    )

                    // Bottle body path with rounded base corners
                    val bodyPath = Path().apply {
                        moveTo(w * 0.36f, h * 0.28f)
                        lineTo(w * 0.64f, h * 0.28f)
                        lineTo(w * 0.64f, h * 0.34f)
                        lineTo(w * 0.78f, h * 0.44f)
                        lineTo(w * 0.78f, h * 0.82f)
                        quadraticBezierTo(w * 0.78f, h * 0.88f, w * 0.70f, h * 0.88f)
                        lineTo(w * 0.30f, h * 0.88f)
                        quadraticBezierTo(w * 0.22f, h * 0.88f, w * 0.22f, h * 0.82f)
                        lineTo(w * 0.22f, h * 0.44f)
                        lineTo(w * 0.36f, h * 0.34f)
                        close()
                    }

                    // Translucent glass bottle body
                    val glassBrush = Brush.linearGradient(
                        colors = listOf(Color(0xFFF1F5F9).copy(alpha = 0.85f), Color(0xFFCBD5E1).copy(alpha = 0.65f), Color(0xFF94A3B8).copy(alpha = 0.75f)),
                        start = Offset(w * 0.22f, h * 0.34f),
                        end = Offset(w * 0.78f, h * 0.88f)
                    )
                    drawPath(path = bodyPath, brush = glassBrush)

                    // Liquid inside bottle (fills ~65% of body)
                    val liquidTop = h * 0.50f
                    val liquidPath = Path().apply {
                        moveTo(w * 0.24f, liquidTop)
                        quadraticBezierTo(w * 0.50f, liquidTop + h * 0.02f, w * 0.76f, liquidTop)
                        lineTo(w * 0.76f, h * 0.81f)
                        quadraticBezierTo(w * 0.76f, h * 0.86f, w * 0.69f, h * 0.86f)
                        lineTo(w * 0.31f, h * 0.86f)
                        quadraticBezierTo(w * 0.24f, h * 0.86f, w * 0.24f, h * 0.81f)
                        close()
                    }
                    val liquidBrush = Brush.linearGradient(
                        colors = listOf(pillColor.lighten(0.20f), pillColor, pillColor.darken(0.30f)),
                        start = Offset(w * 0.24f, liquidTop),
                        end = Offset(w * 0.76f, h * 0.86f)
                    )
                    drawPath(path = liquidPath, brush = liquidBrush)
                    drawPath(path = liquidPath, color = contourColor, style = Stroke(width = w * 0.018f))

                    // Meniscus highlight line
                    drawLine(
                        color = if (isVeryLightPill) Color(0xFF94A3B8).copy(alpha = 0.70f) else Color.White.copy(alpha = 0.70f),
                        start = Offset(w * 0.26f, liquidTop),
                        end = Offset(w * 0.74f, liquidTop),
                        strokeWidth = w * 0.025f
                    )

                    // Prescription cross badge on label (Guard: clinical slate cross on white/light liquids so it never becomes white-on-white)
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.90f),
                        topLeft = Offset(w * 0.38f, h * 0.58f),
                        size = Size(w * 0.24f, h * 0.20f),
                        cornerRadius = CornerRadius(w * 0.03f, w * 0.03f)
                    )
                    if (isVeryLightPill) {
                        drawRoundRect(
                            color = Color(0xFF94A3B8).copy(alpha = 0.55f),
                            topLeft = Offset(w * 0.38f, h * 0.58f),
                            size = Size(w * 0.24f, h * 0.20f),
                            cornerRadius = CornerRadius(w * 0.03f, w * 0.03f),
                            style = Stroke(width = w * 0.015f)
                        )
                    }
                    drawRect(
                        color = detailAccentColor,
                        topLeft = Offset(w * 0.475f, h * 0.61f),
                        size = Size(w * 0.05f, h * 0.14f)
                    )
                    drawRect(
                        color = detailAccentColor,
                        topLeft = Offset(w * 0.43f, h * 0.655f),
                        size = Size(w * 0.14f, h * 0.05f)
                    )

                    // Vertical glass specular refraction streak
                    drawLine(
                        color = Color.White.copy(alpha = 0.50f),
                        start = Offset(w * 0.28f, h * 0.46f),
                        end = Offset(w * 0.28f, h * 0.84f),
                        strokeWidth = w * 0.035f
                    )

                    // Glass contour
                    drawPath(path = bodyPath, color = Color(0xFF64748B).copy(alpha = 0.40f), style = Stroke(width = w * 0.018f))

                    // Ribbed Screw Cap at top
                    val capBrush = Brush.linearGradient(
                        colors = listOf(Color(0xFFFFFFFF), Color(0xFFE2E8F0), Color(0xFF94A3B8)),
                        start = Offset(w * 0.34f, h * 0.14f),
                        end = Offset(w * 0.66f, h * 0.28f)
                    )
                    drawRoundRect(
                        brush = capBrush,
                        topLeft = Offset(w * 0.34f, h * 0.14f),
                        size = Size(w * 0.32f, h * 0.14f),
                        cornerRadius = CornerRadius(w * 0.03f, w * 0.03f)
                    )
                    // Safety ring collar under cap
                    drawRect(
                        color = Color(0xFFCBD5E1),
                        topLeft = Offset(w * 0.36f, h * 0.28f),
                        size = Size(w * 0.28f, h * 0.035f)
                    )
                    // Vertical grip ridges on cap
                    for (i in 1..4) {
                        val rx = w * (0.35f + i * 0.06f)
                        drawLine(
                            color = Color.Black.copy(alpha = 0.18f),
                            start = Offset(rx, h * 0.16f),
                            end = Offset(rx, h * 0.26f),
                            strokeWidth = w * 0.015f
                        )
                    }
                }

                PillShape.INHALER -> {
                    // Bottom contact shadow
                    drawOval(
                        color = Color.Black.copy(alpha = 0.12f),
                        topLeft = Offset(w * 0.22f, h * 0.78f),
                        size = Size(w * 0.64f, h * 0.10f)
                    )

                    // Metallic aerosol canister on top
                    val canisterBrush = Brush.linearGradient(
                        colors = listOf(Color(0xFFF1F5F9), Color(0xFF94A3B8), Color(0xFFE2E8F0), Color(0xFF64748B)),
                        start = Offset(w * 0.28f, h * 0.12f),
                        end = Offset(w * 0.56f, h * 0.12f)
                    )
                    drawRoundRect(
                        brush = canisterBrush,
                        topLeft = Offset(w * 0.28f, h * 0.12f),
                        size = Size(w * 0.28f, h * 0.26f),
                        cornerRadius = CornerRadius(w * 0.04f, w * 0.04f)
                    )
                    // Concave button notch on top of canister
                    drawOval(
                        color = Color(0xFF475569),
                        topLeft = Offset(w * 0.35f, h * 0.11f),
                        size = Size(w * 0.14f, h * 0.03f)
                    )

                    // Plastic Actuator Boot (L-shape)
                    val bootPath = Path().apply {
                        moveTo(w * 0.24f, h * 0.26f)
                        lineTo(w * 0.60f, h * 0.26f)
                        quadraticBezierTo(w * 0.60f, h * 0.52f, w * 0.62f, h * 0.54f)
                        lineTo(w * 0.84f, h * 0.54f)
                        quadraticBezierTo(w * 0.88f, h * 0.54f, w * 0.88f, h * 0.60f)
                        lineTo(w * 0.88f, h * 0.74f)
                        quadraticBezierTo(w * 0.88f, h * 0.80f, w * 0.84f, h * 0.80f)
                        lineTo(w * 0.30f, h * 0.80f)
                        quadraticBezierTo(w * 0.24f, h * 0.80f, w * 0.24f, h * 0.74f)
                        close()
                    }
                    val bootBrush = Brush.linearGradient(
                        colors = listOf(pillColor.lighten(0.30f), pillColor, pillColor.darken(0.25f)),
                        start = Offset(w * 0.24f, h * 0.26f),
                        end = Offset(w * 0.88f, h * 0.80f)
                    )
                    drawPath(path = bootPath, brush = bootBrush)
                    drawPath(path = bootPath, color = contourColor, style = Stroke(width = w * 0.022f))

                    // Mouthpiece ellipse opening rim
                    drawOval(
                        color = if (isVeryDarkPill) Color(0xFF475569) else pillColor.darken(0.35f),
                        topLeft = Offset(w * 0.83f, h * 0.57f),
                        size = Size(w * 0.06f, h * 0.20f)
                    )
                    drawOval(
                        color = Color.White.copy(alpha = 0.85f),
                        topLeft = Offset(w * 0.84f, h * 0.60f),
                        size = Size(w * 0.035f, h * 0.14f)
                    )

                    // Directional gloss highlight on upper curve of boot
                    drawLine(
                        color = Color.White.copy(alpha = if (isVeryDarkPill) 0.32f else 0.55f),
                        start = Offset(w * 0.30f, h * 0.30f),
                        end = Offset(w * 0.30f, h * 0.74f),
                        strokeWidth = w * 0.03f
                    )
                }

                PillShape.INJECTION -> {
                    rotate(degrees = -45f) {
                        // Syringe Barrel (glass cylinder with gradient)
                        val barrelWidth = w * 0.24f
                        val barrelHeight = h * 0.46f
                        val barrelLeft = w * 0.38f
                        val barrelTop = h * 0.30f

                        // Shadow
                        drawRoundRect(
                            color = Color.Black.copy(alpha = 0.12f),
                            topLeft = Offset(barrelLeft, barrelTop + h * 0.03f),
                            size = Size(barrelWidth, barrelHeight),
                            cornerRadius = CornerRadius(w * 0.03f, w * 0.03f)
                        )

                        // Glass barrel body
                        val glassBarrelBrush = Brush.linearGradient(
                            colors = listOf(Color(0xFFF1F5F9).copy(alpha = 0.90f), Color(0xFFCBD5E1).copy(alpha = 0.60f), Color(0xFF94A3B8).copy(alpha = 0.70f)),
                            start = Offset(barrelLeft, barrelTop),
                            end = Offset(barrelLeft + barrelWidth, barrelTop)
                        )
                        drawRoundRect(
                            brush = glassBarrelBrush,
                            topLeft = Offset(barrelLeft, barrelTop),
                            size = Size(barrelWidth, barrelHeight),
                            cornerRadius = CornerRadius(w * 0.03f, w * 0.03f)
                        )

                        // Liquid medication inside barrel (~60% full)
                        val liquidHeight = barrelHeight * 0.60f
                        val liquidBrush = Brush.linearGradient(
                            colors = listOf(pillColor.lighten(0.25f), pillColor, pillColor.darken(0.20f)),
                            start = Offset(barrelLeft + w * 0.02f, barrelTop + barrelHeight - liquidHeight),
                            end = Offset(barrelLeft + barrelWidth - w * 0.02f, barrelTop + barrelHeight)
                        )
                        drawRect(
                            brush = liquidBrush,
                            topLeft = Offset(barrelLeft + w * 0.02f, barrelTop + barrelHeight - liquidHeight),
                            size = Size(barrelWidth - w * 0.04f, liquidHeight)
                        )
                        if (isVeryLightPill || isVeryDarkPill) {
                            drawRect(
                                color = contourColor,
                                topLeft = Offset(barrelLeft + w * 0.02f, barrelTop + barrelHeight - liquidHeight),
                                size = Size(barrelWidth - w * 0.04f, liquidHeight),
                                style = Stroke(width = w * 0.015f)
                            )
                        }

                        // Barrel outline
                        drawRoundRect(
                            color = Color(0xFF64748B).copy(alpha = 0.40f),
                            topLeft = Offset(barrelLeft, barrelTop),
                            size = Size(barrelWidth, barrelHeight),
                            cornerRadius = CornerRadius(w * 0.03f, w * 0.03f),
                            style = Stroke(width = w * 0.015f)
                        )

                        // Measurement tick marks (mL gradations)
                        for (i in 1..4) {
                            val ty = barrelTop + h * (0.08f + i * 0.08f)
                            drawLine(
                                color = Color(0xFF334155),
                                start = Offset(barrelLeft + w * 0.03f, ty),
                                end = Offset(barrelLeft + w * 0.08f, ty),
                                strokeWidth = w * 0.015f
                            )
                        }

                        // Rubber stopper piston inside barrel
                        drawRect(
                            color = Color(0xFF1E293B),
                            topLeft = Offset(barrelLeft + w * 0.02f, barrelTop + barrelHeight - liquidHeight - h * 0.05f),
                            size = Size(barrelWidth - w * 0.04f, h * 0.05f)
                        )

                        // Finger rest flange at barrel top
                        drawRoundRect(
                            color = Color(0xFFCBD5E1),
                            topLeft = Offset(barrelLeft - w * 0.08f, barrelTop - h * 0.03f),
                            size = Size(barrelWidth + w * 0.16f, h * 0.035f),
                            cornerRadius = CornerRadius(w * 0.015f, w * 0.015f)
                        )

                        // Plunger push shaft
                        drawLine(
                            color = Color(0xFF94A3B8),
                            start = Offset(w * 0.50f, barrelTop - h * 0.18f),
                            end = Offset(w * 0.50f, barrelTop),
                            strokeWidth = w * 0.05f
                        )
                        // Thumb push ring/flange
                        drawRoundRect(
                            color = pillColor,
                            topLeft = Offset(w * 0.40f, barrelTop - h * 0.20f),
                            size = Size(w * 0.20f, h * 0.035f),
                            cornerRadius = CornerRadius(w * 0.015f, w * 0.015f)
                        )
                        drawRoundRect(
                            color = contourColor,
                            topLeft = Offset(w * 0.40f, barrelTop - h * 0.20f),
                            size = Size(w * 0.20f, h * 0.035f),
                            cornerRadius = CornerRadius(w * 0.015f, w * 0.015f),
                            style = Stroke(width = w * 0.015f)
                        )

                        // Needle hub base
                        drawRect(
                            color = pillColor,
                            topLeft = Offset(w * 0.45f, barrelTop + barrelHeight),
                            size = Size(w * 0.10f, h * 0.05f)
                        )
                        drawRect(
                            color = contourColor,
                            topLeft = Offset(w * 0.45f, barrelTop + barrelHeight),
                            size = Size(w * 0.10f, h * 0.05f),
                            style = Stroke(width = w * 0.015f)
                        )
                        // Stainless steel needle
                        val needleBrush = Brush.linearGradient(
                            colors = listOf(Color(0xFFE2E8F0), Color(0xFF64748B)),
                            start = Offset(w * 0.50f, barrelTop + barrelHeight + h * 0.05f),
                            end = Offset(w * 0.50f, barrelTop + barrelHeight + h * 0.22f)
                        )
                        drawLine(
                            brush = needleBrush,
                            start = Offset(w * 0.50f, barrelTop + barrelHeight + h * 0.05f),
                            end = Offset(w * 0.50f, barrelTop + barrelHeight + h * 0.22f),
                            strokeWidth = w * 0.03f
                        )
                    }
                }

                PillShape.DROPS -> {
                    // Bottom contact glow
                    drawOval(
                        color = pillColor.darken(0.35f).copy(alpha = 0.20f),
                        topLeft = Offset(w * 0.25f, h * 0.82f),
                        size = Size(w * 0.50f, h * 0.10f)
                    )

                    // Fluid teardrop path
                    val dropPath = Path().apply {
                        moveTo(w * 0.50f, h * 0.14f)
                        cubicTo(w * 0.14f, h * 0.54f, w * 0.18f, h * 0.86f, w * 0.50f, h * 0.86f)
                        cubicTo(w * 0.82f, h * 0.86f, w * 0.86f, h * 0.54f, w * 0.50f, h * 0.14f)
                        close()
                    }

                    // Radial volume gradient (luminous center, rich saturated body, deep rim)
                    val dropBrush = Brush.radialGradient(
                        colors = listOf(pillColor.lighten(0.35f), pillColor, pillColor.darken(0.30f)),
                        center = Offset(w * 0.44f, h * 0.54f),
                        radius = w * 0.44f
                    )
                    drawPath(path = dropPath, brush = dropBrush)
                    drawPath(path = dropPath, color = contourColor, style = Stroke(width = w * 0.025f))

                    // Caustic refraction glow along bottom-right curve
                    drawArc(
                        color = if (isVeryLightPill) Color(0xFF94A3B8).copy(alpha = 0.50f) else pillColor.lighten(0.40f).copy(alpha = 0.70f),
                        startAngle = 30f,
                        sweepAngle = 100f,
                        useCenter = false,
                        topLeft = Offset(w * 0.24f, h * 0.56f),
                        size = Size(w * 0.52f, h * 0.26f),
                        style = Stroke(width = w * 0.035f)
                    )

                    // Primary Specular catchlight (curved white gloss reflection at top-left)
                    drawOval(
                        color = Color.White.copy(alpha = if (isVeryDarkPill) 0.45f else 0.80f),
                        topLeft = Offset(w * 0.36f, h * 0.36f),
                        size = Size(w * 0.14f, h * 0.22f)
                    )
                    // Secondary micro highlight dot
                    drawCircle(
                        color = Color.White.copy(alpha = if (isVeryDarkPill) 0.55f else 0.90f),
                        radius = w * 0.03f,
                        center = Offset(w * 0.42f, h * 0.32f)
                    )
                }

                PillShape.PATCH -> {
                    val patchWidth = w * 0.72f
                    val patchHeight = h * 0.62f
                    val left = (w - patchWidth) / 2f
                    val top = (h - patchHeight) / 2f
                    val cornerRadius = CornerRadius(w * 0.12f, w * 0.12f)

                    // Bottom shadow
                    drawRoundRect(
                        color = Color.Black.copy(alpha = 0.12f),
                        topLeft = Offset(left, top + h * 0.03f),
                        size = Size(patchWidth, patchHeight),
                        cornerRadius = cornerRadius
                    )

                    // Backing adhesive patch with soft gradient
                    val backingBrush = Brush.linearGradient(
                        colors = listOf(pillColor.lighten(0.28f), pillColor, pillColor.darken(0.18f)),
                        start = Offset(left, top),
                        end = Offset(left + patchWidth, top + patchHeight)
                    )
                    drawRoundRect(
                        brush = backingBrush,
                        topLeft = Offset(left, top),
                        size = Size(patchWidth, patchHeight),
                        cornerRadius = cornerRadius
                    )
                    drawRoundRect(
                        color = contourColor,
                        topLeft = Offset(left, top),
                        size = Size(patchWidth, patchHeight),
                        cornerRadius = cornerRadius,
                        style = Stroke(width = w * 0.024f)
                    )

                    // Raised central drug reservoir pad
                    val padWidth = patchWidth * 0.55f
                    val padHeight = patchHeight * 0.55f
                    val padLeft = left + (patchWidth - padWidth) / 2f
                    val padTop = top + (patchHeight - padHeight) / 2f
                    val padBrush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = if (isVeryDarkPill) 0.35f else 0.75f), pillColor.lighten(0.35f), pillColor.darken(0.10f)),
                        center = Offset(padLeft + padWidth * 0.40f, padTop + padHeight * 0.40f),
                        radius = padWidth * 0.70f
                    )
                    drawRoundRect(
                        brush = padBrush,
                        topLeft = Offset(padLeft, padTop),
                        size = Size(padWidth, padHeight),
                        cornerRadius = CornerRadius(w * 0.06f, w * 0.06f)
                    )
                    // Pad bevel border
                    drawRoundRect(
                        color = if (isVeryLightPill) Color(0xFF94A3B8).copy(alpha = 0.55f) else Color.White.copy(alpha = 0.50f),
                        topLeft = Offset(padLeft, padTop),
                        size = Size(padWidth, padHeight),
                        cornerRadius = CornerRadius(w * 0.06f, w * 0.06f),
                        style = Stroke(width = w * 0.02f)
                    )

                    // Breathable micropore dot pattern (Guard: slate pores on white patches so pores stay visible)
                    val poreColor = if (isVeryLightPill) Color(0xFF64748B).copy(alpha = 0.50f) else Color.White.copy(alpha = 0.45f)
                    for (dx in listOf(0.24f, 0.76f)) {
                        for (dy in listOf(0.35f, 0.50f, 0.65f)) {
                            drawCircle(
                                color = poreColor,
                                radius = w * 0.015f,
                                center = Offset(w * dx, h * dy)
                            )
                        }
                    }
                }

                PillShape.SPRAY -> {
                    // Bottom contact shadow
                    drawOval(
                        color = Color.Black.copy(alpha = 0.12f),
                        topLeft = Offset(w * 0.26f, h * 0.86f),
                        size = Size(w * 0.48f, h * 0.08f)
                    )

                    // Cylindrical bottle body with 3D gradient
                    val bottleBrush = Brush.linearGradient(
                        colors = listOf(pillColor.lighten(0.30f), pillColor, pillColor.darken(0.25f)),
                        start = Offset(w * 0.28f, h * 0.44f),
                        end = Offset(w * 0.72f, h * 0.44f)
                    )
                    drawRoundRect(
                        brush = bottleBrush,
                        topLeft = Offset(w * 0.28f, h * 0.44f),
                        size = Size(w * 0.44f, h * 0.44f),
                        cornerRadius = CornerRadius(w * 0.08f, w * 0.08f)
                    )
                    drawRoundRect(
                        color = contourColor,
                        topLeft = Offset(w * 0.28f, h * 0.44f),
                        size = Size(w * 0.44f, h * 0.44f),
                        cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
                        style = Stroke(width = w * 0.024f)
                    )
                    // Bottle specular reflection stripe
                    drawLine(
                        color = Color.White.copy(alpha = if (isVeryDarkPill) 0.30f else 0.45f),
                        start = Offset(w * 0.36f, h * 0.46f),
                        end = Offset(w * 0.36f, h * 0.84f),
                        strokeWidth = w * 0.035f
                    )

                    // Bottle neck
                    val neckBrush = Brush.linearGradient(
                        colors = listOf(pillColor.lighten(0.20f), pillColor.darken(0.20f)),
                        start = Offset(w * 0.42f, h * 0.34f),
                        end = Offset(w * 0.58f, h * 0.34f)
                    )
                    drawRect(
                        brush = neckBrush,
                        topLeft = Offset(w * 0.42f, h * 0.34f),
                        size = Size(w * 0.16f, h * 0.10f)
                    )

                    // Ergonomic two-finger collar pump
                    val collarBrush = Brush.linearGradient(
                        colors = listOf(Color(0xFFF1F5F9), Color(0xFFCBD5E1), Color(0xFF94A3B8)),
                        start = Offset(w * 0.28f, h * 0.29f),
                        end = Offset(w * 0.72f, h * 0.29f)
                    )
                    drawRoundRect(
                        brush = collarBrush,
                        topLeft = Offset(w * 0.28f, h * 0.29f),
                        size = Size(w * 0.44f, h * 0.06f),
                        cornerRadius = CornerRadius(w * 0.025f, w * 0.025f)
                    )

                    // Vertical nozzle pump actuator head
                    val nozzleBrush = Brush.linearGradient(
                        colors = listOf(Color(0xFFFFFFFF), Color(0xFFE2E8F0), Color(0xFF94A3B8)),
                        start = Offset(w * 0.43f, h * 0.14f),
                        end = Offset(w * 0.57f, h * 0.14f)
                    )
                    drawRoundRect(
                        brush = nozzleBrush,
                        topLeft = Offset(w * 0.43f, h * 0.14f),
                        size = Size(w * 0.14f, h * 0.16f),
                        cornerRadius = CornerRadius(w * 0.035f, w * 0.035f)
                    )
                    // Horizontal spray orifice pointing right
                    drawRect(
                        color = Color(0xFF475569),
                        topLeft = Offset(w * 0.54f, h * 0.18f),
                        size = Size(w * 0.05f, h * 0.035f)
                    )

                    // Fine atomized spray mist diffusion plume (Guard: cool slate mist on Light theme when pill is white)
                    val mistColor = (if (!isDarkTheme && isVeryLightPill) Color(0xFF64748B) else pillColor.lighten(0.20f)).copy(alpha = 0.75f)
                    drawCircle(color = mistColor, radius = w * 0.030f, center = Offset(w * 0.66f, h * 0.15f))
                    drawCircle(color = mistColor.copy(alpha = 0.65f), radius = w * 0.040f, center = Offset(w * 0.76f, h * 0.13f))
                    drawCircle(color = mistColor.copy(alpha = 0.55f), radius = w * 0.032f, center = Offset(w * 0.73f, h * 0.23f))
                    drawCircle(color = mistColor.copy(alpha = 0.45f), radius = w * 0.045f, center = Offset(w * 0.85f, h * 0.19f))
                }

                PillShape.SACHET -> {
                    val pouchWidth = w * 0.58f
                    val pouchHeight = h * 0.78f
                    val left = (w - pouchWidth) / 2f
                    val top = (h - pouchHeight) / 2f
                    val cornerRadius = CornerRadius(w * 0.06f, w * 0.06f)

                    // Bottom shadow
                    drawRoundRect(
                        color = Color.Black.copy(alpha = 0.12f),
                        topLeft = Offset(left, top + h * 0.03f),
                        size = Size(pouchWidth, pouchHeight),
                        cornerRadius = cornerRadius
                    )

                    // Metallic foil pouch body with diagonal reflection
                    val foilBrush = Brush.linearGradient(
                        colors = listOf(pillColor.lighten(0.35f), pillColor, pillColor.darken(0.25f), pillColor.lighten(0.20f), pillColor),
                        start = Offset(left, top),
                        end = Offset(left + pouchWidth, top + pouchHeight)
                    )
                    drawRoundRect(
                        brush = foilBrush,
                        topLeft = Offset(left, top),
                        size = Size(pouchWidth, pouchHeight),
                        cornerRadius = cornerRadius
                    )
                    drawRoundRect(
                        color = contourColor,
                        topLeft = Offset(left, top),
                        size = Size(pouchWidth, pouchHeight),
                        cornerRadius = cornerRadius,
                        style = Stroke(width = w * 0.024f)
                    )

                    // Top crimped heat-seal band with embossed texture ribs
                    val sealHeight = h * 0.11f
                    drawRect(
                        color = Color.White.copy(alpha = 0.35f),
                        topLeft = Offset(left, top),
                        size = Size(pouchWidth, sealHeight)
                    )
                    for (i in 1..5) {
                        val sx = left + pouchWidth * (i * 0.16f)
                        drawLine(
                            color = Color.Black.copy(alpha = 0.20f),
                            start = Offset(sx, top),
                            end = Offset(sx, top + sealHeight),
                            strokeWidth = w * 0.015f
                        )
                    }

                    // Bottom crimped heat-seal band with embossed texture ribs
                    drawRect(
                        color = Color.White.copy(alpha = 0.35f),
                        topLeft = Offset(left, top + pouchHeight - sealHeight),
                        size = Size(pouchWidth, sealHeight)
                    )
                    for (i in 1..5) {
                        val sx = left + pouchWidth * (i * 0.16f)
                        drawLine(
                            color = Color.Black.copy(alpha = 0.20f),
                            start = Offset(sx, top + pouchHeight - sealHeight),
                            end = Offset(sx, top + pouchHeight),
                            strokeWidth = w * 0.015f
                        )
                    }

                    // Precision tear notch on upper-right edge
                    val notchY = top + h * 0.22f
                    val notchPath = Path().apply {
                        moveTo(left + pouchWidth, notchY)
                        lineTo(left + pouchWidth - w * 0.07f, notchY + h * 0.03f)
                        lineTo(left + pouchWidth, notchY + h * 0.06f)
                        close()
                    }
                    drawPath(notchPath, color = if (isVeryDarkPill) Color.Black else pillColor.darken(0.45f))
                    drawLine(
                        color = Color.White.copy(alpha = 0.70f),
                        start = Offset(left + pouchWidth, notchY),
                        end = Offset(left + pouchWidth - w * 0.07f, notchY + h * 0.03f),
                        strokeWidth = w * 0.02f
                    )

                    // Pill/Powder indicator graphic on packet center (Guard: clinical slate center emblem on white sachets)
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.85f),
                        topLeft = Offset(w * 0.38f, h * 0.44f),
                        size = Size(w * 0.24f, h * 0.16f),
                        cornerRadius = CornerRadius(w * 0.03f, w * 0.03f)
                    )
                    if (isVeryLightPill) {
                        drawRoundRect(
                            color = Color(0xFF94A3B8).copy(alpha = 0.55f),
                            topLeft = Offset(w * 0.38f, h * 0.44f),
                            size = Size(w * 0.24f, h * 0.16f),
                            cornerRadius = CornerRadius(w * 0.03f, w * 0.03f),
                            style = Stroke(width = w * 0.015f)
                        )
                    }
                    drawCircle(
                        color = detailAccentColor,
                        radius = w * 0.04f,
                        center = Offset(w * 0.50f, h * 0.52f)
                    )
                }
            }
        }
    }
}

@Composable
fun PillShapeSelector(
    selectedShape: PillShape,
    selectedColorHex: String,
    onShapeSelected: (PillShape) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(com.example.dosezy.R.string.med_shape_label),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(modifier = Modifier.height(10.dp))

        // Uniform 3x3 grid of equal-sized cards
        val chunkedShapes = PillShape.values().toList().chunked(3)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            chunkedShapes.forEach { rowShapes ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowShapes.forEach { shape ->
                        val isSelected = (shape == selectedShape)
                        Surface(
                            shape = RoundedCornerShape(14.dp), // Squircle per Rule 12
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            border = if (com.example.dosezy.ui.theme.LocalStrongBorders.current) {
                                if (isSelected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                else com.example.dosezy.ui.theme.dosezyStrongBorder(width = 1.dp)
                            } else null,
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onShapeSelected(shape) }
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp, horizontal = 2.dp)
                            ) {
                                PillShapeVisual(
                                    shape = shape,
                                    colorHex = selectedColorHex,
                                    size = 32.dp
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = shape.getLocalizedName(),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 11.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    // Guard: Pad incomplete rows with spacers so single items preserve consistent column width
                    repeat(3 - rowShapes.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
fun PillColorSelector(
    selectedColorHex: String,
    onColorSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    selectedShape: PillShape = PillShape.ROUND
) {
    SwatchColorPaletteGrid(
        title = stringResource(com.example.dosezy.R.string.med_color_label),
        selectedColorHex = selectedColorHex,
        onColorSelected = onColorSelected,
        modifier = modifier,
        previewSubtitle = selectedShape.getLocalizedName(),
        previewGraphic = { currentHex ->
            PillShapeVisual(
                shape = selectedShape,
                colorHex = currentHex,
                size = 48.dp
            )
        },
        selectedShape = selectedShape
    )
}

@Composable
internal fun SwatchColorPaletteGrid(
    title: String,
    selectedColorHex: String,
    onColorSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    previewSubtitle: String? = null,
    previewGraphic: (@Composable (String) -> Unit)? = null,
    selectedShape: PillShape = PillShape.ROUND
) {
    val context = LocalContext.current
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    var showCustomColorPicker by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var lastCustomColorHex by remember { mutableStateOf(loadLastCustomPillColor(context)) }
    val isCustomSelected = !isPresetPillColor(selectedColorHex)
    val customButtonCd = stringResource(com.example.dosezy.R.string.med_color_custom)

    // Guard: Two equal 6-column rows (11 preset swatches including White + 1 Custom picker trigger) prevent overflow on narrow screens (#177)
    val firstRowPresets = PRESET_PILL_COLORS.take(6)
    val secondRowPresets = PRESET_PILL_COLORS.drop(6)

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            firstRowPresets.forEach { hex ->
                PresetColorSwatchCell(
                    hex = hex,
                    isSelected = hex.equals(selectedColorHex.trim(), ignoreCase = true),
                    isDarkTheme = isDarkTheme,
                    onClick = { onColorSelected(hex) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            secondRowPresets.forEach { hex ->
                PresetColorSwatchCell(
                    hex = hex,
                    isSelected = hex.equals(selectedColorHex.trim(), ignoreCase = true),
                    isDarkTheme = isDarkTheme,
                    onClick = { onColorSelected(hex) },
                    modifier = Modifier.weight(1f)
                )
            }

            // Custom Color Picker Trigger (Slot 12)
            val customColor = parseHexColor(selectedColorHex)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .semantics {
                        role = Role.Button
                        contentDescription = customButtonCd
                    }
                    .clickable {
                        lastCustomColorHex = loadLastCustomPillColor(context)
                        showCustomColorPicker = true
                    },
                contentAlignment = Alignment.Center
            ) {
                if (isCustomSelected) {
                    val strongBorders = LocalStrongBorders.current
                    val customLum = customColor.luminance()
                    val needsContrastRim = (!isDarkTheme && customLum > 0.75f) || (isDarkTheme && customLum < 0.14f)
                    val customBorderColor = resolveSwatchBorderColor(
                        swatchColor = customColor,
                        isSelected = true,
                        isDarkTheme = isDarkTheme,
                        selectedColor = MaterialTheme.colorScheme.onSurface,
                        outlineColor = MaterialTheme.colorScheme.outline
                    )
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(customColor)
                            .then(
                                if (strongBorders || needsContrastRim) {
                                    Modifier.border(
                                        width = if (strongBorders) 3.dp else 1.dp,
                                        color = customBorderColor,
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                } else {
                                    Modifier
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = contrastingContentColor(customColor),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else {
                    val spectrumBrush = remember {
                        Brush.sweepGradient(
                            colors = listOf(
                                Color(0xFFEF4444),
                                Color(0xFFF59E0B),
                                Color(0xFF10B981),
                                Color(0xFF06B6D4),
                                Color(0xFF3B82F6),
                                Color(0xFF8B5CF6),
                                Color(0xFFEC4899),
                                Color(0xFFEF4444)
                            )
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(brush = spectrumBrush)
                            .padding(2.5.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surface),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }

    if (showCustomColorPicker) {
        val initialHex = if (isCustomSelected) {
            normalizeHexColorInput(selectedColorHex) ?: "#1193D4"
        } else {
            lastCustomColorHex ?: normalizeHexColorInput(selectedColorHex) ?: "#1193D4"
        }
        CustomPillColorDialog(
            initialHex = initialHex,
            selectedShape = selectedShape,
            lastCustomColorHex = lastCustomColorHex,
            onDismiss = { showCustomColorPicker = false },
            onColorConfirmed = { pickedHex ->
                saveLastCustomPillColor(context, pickedHex)
                lastCustomColorHex = pickedHex
                onColorSelected(pickedHex)
                showCustomColorPicker = false
            },
            previewSubtitle = previewSubtitle,
            previewGraphic = previewGraphic
        )
    }
}

@Composable
internal fun PresetColorSwatchCell(
    hex: String,
    isSelected: Boolean,
    isDarkTheme: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strongBorders = LocalStrongBorders.current
    val color = parseHexColor(hex)
    val lum = color.luminance()
    val needsContrastRim = (!isDarkTheme && lum > 0.75f) || (isDarkTheme && lum < 0.14f)
    val borderColor = resolveSwatchBorderColor(
        swatchColor = color,
        isSelected = isSelected,
        isDarkTheme = isDarkTheme,
        selectedColor = MaterialTheme.colorScheme.onSurface,
        outlineColor = MaterialTheme.colorScheme.outline
    )
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(color)
                .then(
                    if (strongBorders || needsContrastRim) {
                        Modifier.border(
                            width = if (isSelected && strongBorders) 3.dp else 1.dp,
                            color = borderColor,
                            shape = RoundedCornerShape(10.dp)
                        )
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            if (isSelected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = contrastingContentColor(color),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun CustomPillColorDialog(
    initialHex: String,
    selectedShape: PillShape,
    lastCustomColorHex: String?,
    onDismiss: () -> Unit,
    onColorConfirmed: (String) -> Unit,
    previewSubtitle: String? = null,
    previewGraphic: (@Composable (String) -> Unit)? = null
) {
    val initialColor = remember(initialHex) { parseHexColor(initialHex) }
    val initialHsv = remember(initialColor) { rgbToHsv(initialColor) }
    // Guard: Persist active HSV/hex editor state across Activity recreations (#BUG-COLOR-PICKER-STATELOSS)
    var hue by androidx.compose.runtime.saveable.rememberSaveable(initialHex) { mutableStateOf(initialHsv.first) }
    var saturation by androidx.compose.runtime.saveable.rememberSaveable(initialHex) { mutableStateOf(initialHsv.second) }
    var brightness by androidx.compose.runtime.saveable.rememberSaveable(initialHex) { mutableStateOf(initialHsv.third) }
    var hexInput by androidx.compose.runtime.saveable.rememberSaveable(initialHex) { mutableStateOf(normalizeHexColorInput(initialHex) ?: "#1193D4") }
    var isHexError by androidx.compose.runtime.saveable.rememberSaveable(initialHex) { mutableStateOf(false) }

    val currentHex = remember(hue, saturation, brightness) { hsvToHex(hue, saturation, brightness) }
    val currentColor = remember(currentHex) { parseHexColor(currentHex) }
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f

    fun syncFromValidHex(normalizedHex: String) {
        val parsed = parseHexColor(normalizedHex)
        val (h, s, v) = rgbToHsv(parsed)
        if (s > 0.001f) {
            hue = h
        }
        saturation = s
        brightness = v
        hexInput = normalizedHex
        isHexError = false
    }

    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        tonalElevation = 0.dp,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Palette,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(com.example.dosezy.R.string.med_color_custom_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Live Pill + Swatch Preview Card (theme-aware frame supporting borderless and Strong Borders modes)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    border = dosezyStrongBorder(width = 1.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (previewGraphic != null) {
                            previewGraphic(currentHex)
                        } else {
                            PillShapeVisual(
                                shape = selectedShape,
                                colorHex = currentHex,
                                size = 48.dp
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = currentHex,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = previewSubtitle ?: selectedShape.getLocalizedName(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        val strongBorders = LocalStrongBorders.current
                        val previewLum = currentColor.luminance()
                        val previewNeedsContrastRim = (!isDarkTheme && previewLum > 0.75f) || (isDarkTheme && previewLum < 0.14f)
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(currentColor)
                                .then(
                                    if (strongBorders || previewNeedsContrastRim) {
                                        Modifier.border(
                                            width = 1.dp,
                                            color = resolveSwatchBorderColor(
                                                swatchColor = currentColor,
                                                isSelected = false,
                                                isDarkTheme = isDarkTheme,
                                                selectedColor = MaterialTheme.colorScheme.onSurface,
                                                outlineColor = MaterialTheme.colorScheme.outline
                                            ),
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                        )
                    }
                }

                // Quick-reuse last picked custom color if available and distinct from current preview
                if (!lastCustomColorHex.isNullOrBlank()) {
                    val lastColor = parseHexColor(lastCustomColorHex)
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = dosezyStrongBorder(width = 1.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { syncFromValidHex(lastCustomColorHex) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(com.example.dosezy.R.string.med_color_last_used),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(lastColor)
                                    .border(
                                        width = 1.dp,
                                        color = resolveSwatchBorderColor(
                                            swatchColor = lastColor,
                                            isSelected = false,
                                            isDarkTheme = isDarkTheme,
                                            selectedColor = MaterialTheme.colorScheme.onSurface,
                                            outlineColor = MaterialTheme.colorScheme.outline
                                        ),
                                        shape = RoundedCornerShape(6.dp)
                                    )
                            )
                            Text(
                                text = lastCustomColorHex,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Interactive HSV Color Wheel
                HsvColorWheel(
                    hue = hue,
                    saturation = saturation,
                    brightness = brightness,
                    selectedColor = currentColor,
                    isDarkTheme = isDarkTheme,
                    onHueSaturationChanged = { newHue, newSat ->
                        hue = newHue
                        saturation = newSat
                        hexInput = hsvToHex(newHue, newSat, brightness)
                        isHexError = false
                    },
                    modifier = Modifier.size(184.dp)
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Brightness / Value Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(com.example.dosezy.R.string.med_color_brightness_label),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${(brightness * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                BrightnessSliderBar(
                    hue = hue,
                    saturation = saturation,
                    brightness = brightness,
                    onBrightnessChanged = { newValue ->
                        brightness = newValue
                        hexInput = hsvToHex(hue, saturation, newValue)
                        isHexError = false
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(30.dp)
                )

                Spacer(modifier = Modifier.height(12.dp))

                // Direct Hex Input (#RRGGBB)
                OutlinedTextField(
                    value = hexInput,
                    onValueChange = { raw ->
                        val cleaned = raw.uppercase(Locale.ROOT).take(7)
                        hexInput = cleaned
                        val normalized = normalizeHexColorInput(cleaned)
                        if (normalized != null) {
                            syncFromValidHex(normalized)
                        } else {
                            isHexError = cleaned.isNotBlank()
                        }
                    },
                    label = { Text(stringResource(com.example.dosezy.R.string.med_color_hex_label)) },
                    placeholder = { Text("#1193D4") },
                    singleLine = true,
                    isError = isHexError,
                    supportingText = if (isHexError) {
                        { Text(stringResource(com.example.dosezy.R.string.med_color_hex_invalid)) }
                    } else null,
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = dosezyFieldUnfocusedBorderColor()
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        dismissButton = {
            DialogCancelButton(onClick = onDismiss)
        },
        confirmButton = {
            Button(
                onClick = {
                    val confirmed = normalizeHexColorInput(hexInput) ?: currentHex
                    onColorConfirmed(confirmed)
                },
                enabled = !isHexError,
                shape = RoundedCornerShape(12.dp), // Guard: Squircle dialog confirm button (Rule 12)
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text(stringResource(com.example.dosezy.R.string.action_apply))
            }
        }
    )
}

@Composable
private fun HsvColorWheel(
    hue: Float,
    saturation: Float,
    brightness: Float,
    selectedColor: Color,
    isDarkTheme: Boolean,
    onHueSaturationChanged: (Float, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val outlineColor = MaterialTheme.colorScheme.outline.copy(alpha = if (isDarkTheme) 0.45f else 0.35f)

    fun updateFromOffset(offset: Offset, size: Size) {
        val radius = min(size.width, size.height) / 2f
        if (radius <= 0f) return
        val dx = offset.x - (size.width / 2f)
        val dy = offset.y - (size.height / 2f)
        val distance = hypot(dx, dy)
        val sat = (distance / radius).coerceIn(0f, 1f)
        var angleDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
        if (angleDeg < 0f) angleDeg += 360f
        onHueSaturationChanged(angleDeg.coerceIn(0f, 360f), sat)
    }

    Canvas(
        modifier = modifier
            .aspectRatio(1f)
            .pointerInput(Unit) {
                detectTapGestures { pos ->
                    updateFromOffset(pos, Size(size.width.toFloat(), size.height.toFloat()))
                }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { start ->
                        updateFromOffset(start, Size(size.width.toFloat(), size.height.toFloat()))
                    }
                ) { change, _ ->
                    change.consume()
                    updateFromOffset(change.position, Size(size.width.toFloat(), size.height.toFloat()))
                }
            }
    ) {
        val radius = min(size.width, size.height) / 2f
        val hueStops = listOf(0f, 60f, 120f, 180f, 240f, 300f, 360f).map { deg ->
            Color.hsv(deg % 360f, 1f, brightness.coerceIn(0f, 1f))
        }
        drawCircle(
            brush = Brush.sweepGradient(colors = hueStops, center = center),
            radius = radius,
            center = center
        )

        val centerDesat = Color.hsv(0f, 0f, brightness.coerceIn(0f, 1f))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(centerDesat, centerDesat.copy(alpha = 0f)),
                center = center,
                radius = radius
            ),
            radius = radius,
            center = center
        )

        drawCircle(
            color = outlineColor,
            radius = radius,
            center = center,
            style = Stroke(width = 1.5.dp.toPx())
        )

        // Thumb indicator
        val rad = Math.toRadians(hue.toDouble())
        val dist = saturation.coerceIn(0f, 1f) * radius
        val thumbCenter = Offset(
            x = center.x + (cos(rad) * dist).toFloat(),
            y = center.y + (sin(rad) * dist).toFloat()
        )
        val thumbRadius = 9.dp.toPx()
        drawCircle(color = selectedColor, radius = thumbRadius, center = thumbCenter)
        drawCircle(
            color = Color.White,
            radius = thumbRadius,
            center = thumbCenter,
            style = Stroke(width = 2.5.dp.toPx())
        )
        drawCircle(
            color = Color.Black.copy(alpha = 0.65f),
            radius = thumbRadius + 1.5.dp.toPx(),
            center = thumbCenter,
            style = Stroke(width = 1.dp.toPx())
        )
    }
}

@Composable
private fun BrightnessSliderBar(
    hue: Float,
    saturation: Float,
    brightness: Float,
    onBrightnessChanged: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val outlineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    val fullBrightColor = Color.hsv(hue.coerceIn(0f, 360f).let { if (it >= 360f) 0f else it }, saturation.coerceIn(0f, 1f), 1f)
    val currentColor = Color.hsv(hue.coerceIn(0f, 360f).let { if (it >= 360f) 0f else it }, saturation.coerceIn(0f, 1f), brightness.coerceIn(0f, 1f))

    fun updateFromX(x: Float, width: Float) {
        if (width <= 0f) return
        onBrightnessChanged((x / width).coerceIn(0f, 1f))
    }

    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .pointerInput(Unit) {
                detectTapGestures { pos ->
                    updateFromX(pos.x, size.width.toFloat())
                }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { start ->
                        updateFromX(start.x, size.width.toFloat())
                    }
                ) { change, _ ->
                    change.consume()
                    updateFromX(change.position.x, size.width.toFloat())
                }
            }
    ) {
        val corner = CornerRadius(10.dp.toPx(), 10.dp.toPx())
        drawRoundRect(
            brush = Brush.horizontalGradient(listOf(Color.Black, fullBrightColor)),
            cornerRadius = corner
        )
        drawRoundRect(
            color = outlineColor,
            cornerRadius = corner,
            style = Stroke(width = 1.2.dp.toPx())
        )

        val thumbX = (brightness.coerceIn(0f, 1f) * size.width).coerceIn(10.dp.toPx(), (size.width - 10.dp.toPx()).coerceAtLeast(10.dp.toPx()))
        val thumbCenter = Offset(thumbX, size.height / 2f)
        val thumbRadius = 9.dp.toPx()
        drawCircle(color = currentColor, radius = thumbRadius, center = thumbCenter)
        drawCircle(
            color = Color.White,
            radius = thumbRadius,
            center = thumbCenter,
            style = Stroke(width = 2.5.dp.toPx())
        )
        drawCircle(
            color = Color.Black.copy(alpha = 0.65f),
            radius = thumbRadius + 1.5.dp.toPx(),
            center = thumbCenter,
            style = Stroke(width = 1.dp.toPx())
        )
    }
}

@Composable
fun PillVisualDialog(
    selectedShape: PillShape,
    selectedColorHex: String,
    onShapeSelected: (PillShape) -> Unit,
    onColorSelected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        tonalElevation = 0.dp,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Palette,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(com.example.dosezy.R.string.med_shape_label),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                // Live Preview inside theme-aware squircle frame so white or dark pills remain clearly visible in Light/Dark modes
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = com.example.dosezy.ui.theme.dosezyStrongBorder(width = 1.dp),
                        modifier = Modifier.size(88.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            PillShapeVisual(
                                shape = selectedShape,
                                colorHex = selectedColorHex,
                                size = 64.dp
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Shapes Grid
                PillShapeSelector(
                    selectedShape = selectedShape,
                    selectedColorHex = selectedColorHex,
                    onShapeSelected = onShapeSelected
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Color Palette
                PillColorSelector(
                    selectedColorHex = selectedColorHex,
                    onColorSelected = onColorSelected,
                    selectedShape = selectedShape
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp), // Guard: Squircle dialog confirm button (Rule 12)
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text(stringResource(android.R.string.ok))
            }
        }
    )
}
