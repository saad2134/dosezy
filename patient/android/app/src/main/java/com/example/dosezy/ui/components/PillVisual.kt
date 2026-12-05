/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.data.model.PillShape
import com.example.dosezy.data.model.getLocalizedName

val PRESET_PILL_COLORS = listOf(
    "#1193D4", // Dosezy Blue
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
        val clean = hex.removePrefix("#")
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

                    // 4. Debossed Pharmaceutical Score Line (vertical groove inside plateau; no prohibition sign)
                    val scoreTop = h * 0.26f
                    val scoreBottom = h * 0.74f
                    // Shadow groove
                    drawLine(
                        color = pillColor.darken(0.45f),
                        start = Offset(w * 0.49f, scoreTop),
                        end = Offset(w * 0.49f, scoreBottom),
                        strokeWidth = w * 0.045f
                    )
                    // Highlight bevel edge
                    drawLine(
                        color = Color.White.copy(alpha = 0.60f),
                        start = Offset(w * 0.525f, scoreTop),
                        end = Offset(w * 0.525f, scoreBottom),
                        strokeWidth = w * 0.025f
                    )

                    // 5. Specular Gloss Arc on Upper-Left Rim (glossy coated tablet finish)
                    drawArc(
                        color = Color.White.copy(alpha = 0.50f),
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
                        drawPath(glossPath, color = Color.White.copy(alpha = 0.50f))

                        // 4. Catchlight on left rounded tip
                        drawCircle(
                            color = Color.White.copy(alpha = 0.65f),
                            radius = w * 0.035f,
                            center = Offset(left + radius * 0.65f, top + radius * 0.65f)
                        )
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
                        // Debossed vertical score line (within inner plateau)
                        drawLine(
                            color = pillColor.darken(0.45f),
                            start = Offset(w * 0.49f, h * 0.32f),
                            end = Offset(w * 0.49f, h * 0.66f),
                            strokeWidth = w * 0.045f
                        )
                        drawLine(
                            color = Color.White.copy(alpha = 0.60f),
                            start = Offset(w * 0.525f, h * 0.32f),
                            end = Offset(w * 0.525f, h * 0.66f),
                            strokeWidth = w * 0.025f
                        )
                        // Specular catchlight arc on upper rim
                        drawArc(
                            color = Color.White.copy(alpha = 0.50f),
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

                    // Meniscus highlight line
                    drawLine(
                        color = Color.White.copy(alpha = 0.70f),
                        start = Offset(w * 0.26f, liquidTop),
                        end = Offset(w * 0.74f, liquidTop),
                        strokeWidth = w * 0.025f
                    )

                    // Prescription cross badge on label
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.90f),
                        topLeft = Offset(w * 0.38f, h * 0.58f),
                        size = Size(w * 0.24f, h * 0.20f),
                        cornerRadius = CornerRadius(w * 0.03f, w * 0.03f)
                    )
                    drawRect(
                        color = pillColor,
                        topLeft = Offset(w * 0.475f, h * 0.61f),
                        size = Size(w * 0.05f, h * 0.14f)
                    )
                    drawRect(
                        color = pillColor,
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

                    // Mouthpiece ellipse opening rim
                    drawOval(
                        color = pillColor.darken(0.35f),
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
                        color = Color.White.copy(alpha = 0.55f),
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

                        // Needle hub base
                        drawRect(
                            color = pillColor,
                            topLeft = Offset(w * 0.45f, barrelTop + barrelHeight),
                            size = Size(w * 0.10f, h * 0.05f)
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

                    // Caustic refraction glow along bottom-right curve
                    drawArc(
                        color = pillColor.lighten(0.40f).copy(alpha = 0.70f),
                        startAngle = 30f,
                        sweepAngle = 100f,
                        useCenter = false,
                        topLeft = Offset(w * 0.24f, h * 0.56f),
                        size = Size(w * 0.52f, h * 0.26f),
                        style = Stroke(width = w * 0.035f)
                    )

                    // Primary Specular catchlight (curved white gloss reflection at top-left)
                    drawOval(
                        color = Color.White.copy(alpha = 0.80f),
                        topLeft = Offset(w * 0.36f, h * 0.36f),
                        size = Size(w * 0.14f, h * 0.22f)
                    )
                    // Secondary micro highlight dot
                    drawCircle(
                        color = Color.White.copy(alpha = 0.90f),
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

                    // Raised central drug reservoir pad
                    val padWidth = patchWidth * 0.55f
                    val padHeight = patchHeight * 0.55f
                    val padLeft = left + (patchWidth - padWidth) / 2f
                    val padTop = top + (patchHeight - padHeight) / 2f
                    val padBrush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.75f), pillColor.lighten(0.35f), pillColor.darken(0.10f)),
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
                        color = Color.White.copy(alpha = 0.50f),
                        topLeft = Offset(padLeft, padTop),
                        size = Size(padWidth, padHeight),
                        cornerRadius = CornerRadius(w * 0.06f, w * 0.06f),
                        style = Stroke(width = w * 0.02f)
                    )

                    // Breathable micropore dot pattern
                    for (dx in listOf(0.24f, 0.76f)) {
                        for (dy in listOf(0.35f, 0.50f, 0.65f)) {
                            drawCircle(
                                color = Color.White.copy(alpha = 0.45f),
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
                    // Bottle specular reflection stripe
                    drawLine(
                        color = Color.White.copy(alpha = 0.45f),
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

                    // Fine atomized spray mist diffusion plume
                    val mistColor = pillColor.lighten(0.20f).copy(alpha = 0.75f)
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
                    drawPath(notchPath, color = pillColor.darken(0.45f))
                    drawLine(
                        color = Color.White.copy(alpha = 0.70f),
                        start = Offset(left + pouchWidth, notchY),
                        end = Offset(left + pouchWidth - w * 0.07f, notchY + h * 0.03f),
                        strokeWidth = w * 0.02f
                    )

                    // Pill/Powder indicator graphic on packet center
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.85f),
                        topLeft = Offset(w * 0.38f, h * 0.44f),
                        size = Size(w * 0.24f, h * 0.16f),
                        cornerRadius = CornerRadius(w * 0.03f, w * 0.03f)
                    )
                    drawCircle(
                        color = pillColor,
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
                            border = BorderStroke(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
                            ),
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PillColorSelector(
    selectedColorHex: String,
    onColorSelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(com.example.dosezy.R.string.med_color_label),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            PRESET_PILL_COLORS.take(5).forEach { hex ->
                val color = parseHexColor(hex)
                val isSelected = hex.equals(selectedColorHex, ignoreCase = true)
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onColorSelected(hex) },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(color)
                            .border(
                                width = if (isSelected) 3.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.onSurface else Color.White.copy(alpha = 0.4f),
                                shape = RoundedCornerShape(10.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            PRESET_PILL_COLORS.drop(5).forEach { hex ->
                val color = parseHexColor(hex)
                val isSelected = hex.equals(selectedColorHex, ignoreCase = true)
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onColorSelected(hex) },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(color)
                            .border(
                                width = if (isSelected) 3.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.onSurface else Color.White.copy(alpha = 0.4f),
                                shape = RoundedCornerShape(10.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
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
        title = {
            Text(
                text = stringResource(com.example.dosezy.R.string.med_shape_label),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                // Live Preview
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    PillShapeVisual(
                        shape = selectedShape,
                        colorHex = selectedColorHex,
                        size = 64.dp
                    )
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
                    onColorSelected = onColorSelected
                )
            }
        },
        confirmButton = {
            androidx.compose.material3.Button(
                onClick = onDismiss,
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF1193D4),
                    contentColor = Color.White
                )
            ) {
                Text(stringResource(android.R.string.ok))
            }
        }
    )
}
