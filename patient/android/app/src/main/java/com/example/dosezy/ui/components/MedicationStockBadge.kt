/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.R
import com.example.dosezy.ui.theme.dosezyStrongBorder
import com.example.dosezy.utils.DosageFormatUtils

internal const val STOCK_BADGE_FONT_SIZE_SP = 11
internal const val STOCK_BADGE_LINE_HEIGHT_SP = 13

// Guard: Trigger low-stock warning if stock is at or below refill threshold, lower than required dose, or depleted (#144)
internal fun isStockBadgeLow(
    currentStock: Double,
    doseAmount: Double,
    refillThreshold: Double?
): Boolean {
    return (refillThreshold != null && currentStock <= refillThreshold) ||
        currentStock < doseAmount ||
        currentStock <= 0.0
}

/**
 * Reusable squircle chip for displaying medication inventory stock and low-stock refill warnings,
 * mirroring the compact line spacing and geometry of MedicationNoteChip.
 */
@Composable
fun MedicationStockBadge(
    currentStock: Double,
    doseAmount: Double,
    refillThreshold: Double?,
    modifier: Modifier = Modifier,
    isDarkTheme: Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f,
    contentPadding: PaddingValues = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
) {
    val isLowStock = isStockBadgeLow(
        currentStock = currentStock,
        doseAmount = doseAmount,
        refillThreshold = refillThreshold
    )
    val containerBg = if (isLowStock) {
        if (isDarkTheme) Color(0xFF3F1313) else Color(0xFFFEE2E2)
    } else {
        if (isDarkTheme) Color(0xFF0F2D14) else Color(0xFFD1FAE5)
    }
    val contentColor = if (isLowStock) {
        if (isDarkTheme) Color(0xFFFCA5A5) else Color(0xFFB91C1C)
    } else {
        if (isDarkTheme) Color(0xFFA7F3D0) else Color(0xFF065F46)
    }
    val badgeBorderColor = if (isLowStock) Color(0xFFEF4444) else Color(0xFF10B981)
    val stockFmt = DosageFormatUtils.formatStockQuantity(currentStock)

    Surface(
        color = containerBg,
        shape = RoundedCornerShape(8.dp),
        border = dosezyStrongBorder(color = badgeBorderColor, width = 1.dp),
        modifier = modifier
    ) {
        // Guard: Set explicit compact lineHeight so Surface's default 24.sp bodyLarge leading does not leave a blank-line gap on wrap
        Text(
            text = if (isLowStock) {
                stringResource(R.string.med_stock_refill_warning_badge, stockFmt)
            } else {
                stringResource(R.string.med_stock_badge, stockFmt)
            },
            color = contentColor,
            fontSize = STOCK_BADGE_FONT_SIZE_SP.sp,
            lineHeight = STOCK_BADGE_LINE_HEIGHT_SP.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(contentPadding)
        )
    }
}
