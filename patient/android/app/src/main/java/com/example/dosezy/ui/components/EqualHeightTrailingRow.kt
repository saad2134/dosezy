/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Measures [mainContent] at its real bounded width (preserving FlowRow wrapping height) before sizing
 * [trailingContent] to fill the resolved card height. Unlike IntrinsicSize.Max, this never clamps
 * rows containing FlowRow to single-line height.
 */
@Composable
fun EqualHeightTrailingRow(
    trailingWidth: Dp,
    trailingSpacing: Dp,
    modifier: Modifier = Modifier,
    minRowHeight: Dp = 0.dp,
    mainContent: @Composable () -> Unit,
    trailingContent: @Composable () -> Unit
) {
    SubcomposeLayout(modifier = modifier) { constraints ->
        val spacingPx = trailingSpacing.roundToPx()
        val trailingWidthPx = trailingWidth.roundToPx()
        val minHeightPx = minRowHeight.roundToPx()
        val maxTotalWidth = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            trailingWidthPx + spacingPx
        }
        val maxMainWidth = (maxTotalWidth - trailingWidthPx - spacingPx).coerceAtLeast(0)

        // Guard: Measure FlowRow-bearing content at actual column width so wrapped lines never clip bottom rows like dosage
        val mainPlaceables = subcompose("main", mainContent).map {
            it.measure(
                Constraints(
                    minWidth = maxMainWidth,
                    maxWidth = maxMainWidth,
                    minHeight = 0,
                    maxHeight = constraints.maxHeight
                )
            )
        }
        val mainHeight = mainPlaceables.maxOfOrNull { it.height } ?: 0

        val trailingMeasurables = subcompose("trailing", trailingContent)
        val trailingMinHeight = trailingMeasurables.maxOfOrNull {
            it.minIntrinsicHeight(trailingWidthPx)
        } ?: 0
        val rowHeight = maxOf(mainHeight, minHeightPx, trailingMinHeight)

        val trailingPlaceables = trailingMeasurables.map {
            it.measure(Constraints.fixed(trailingWidthPx, rowHeight))
        }

        val totalWidth = (mainPlaceables.maxOfOrNull { it.width } ?: maxMainWidth) + spacingPx + trailingWidthPx
        val layoutWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else totalWidth

        layout(layoutWidth, rowHeight) {
            mainPlaceables.forEach { placeable ->
                val y = ((rowHeight - placeable.height) / 2).coerceAtLeast(0)
                placeable.placeRelative(0, y)
            }
            val trailingX = (layoutWidth - trailingWidthPx).coerceAtLeast(0)
            trailingPlaceables.forEach { placeable ->
                placeable.placeRelative(trailingX, 0)
            }
        }
    }
}
