/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.ui.theme.dosezyStrongBorder
import com.example.dosezy.utils.DosageFormatUtils

/**
 * Reusable squircle chip for displaying medication doctor notes and instructions,
 * mirroring the geometry and aesthetic of the stock indicator chip.
 */
@Composable
fun MedicationNoteChip(
    note: String?,
    modifier: Modifier = Modifier,
    maxLines: Int = 2,
    textAlign: TextAlign = TextAlign.Start
) {
    if (note.isNullOrBlank()) return
    val noteText = DosageFormatUtils.normalizeNoteCapitalization(note) ?: return
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    // Guard: High-contrast amber palette satisfying WCAG 2.2 AA contrast standards (#F10)
    val containerBg = if (isDark) Color(0xFF381A05) else Color(0xFFFEF3C7)
    val contentColor = if (isDark) Color(0xFFFDBA74) else Color(0xFF92400E)

    Surface(
        color = containerBg,
        shape = RoundedCornerShape(8.dp),
        border = dosezyStrongBorder(color = Color(0xFFF59E0B), width = 1.dp),
        modifier = modifier
    ) {
        // Guard: Set explicit compact lineHeight so Surface's default 24.sp bodyLarge leading does not leave a blank-line gap on wrap
        Text(
            text = "📝 $noteText",
            color = contentColor,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            textAlign = textAlign,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}
