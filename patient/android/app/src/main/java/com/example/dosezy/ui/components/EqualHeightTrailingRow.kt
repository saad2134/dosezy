/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Measures [mainContent] at its real bounded width (preserving FlowRow wrapping height) before sizing
 * [trailingContent] to fill the resolved card height. Uses standard Layout instead of SubcomposeLayout
 * so parent containers like HomeTimelineView can safely query IntrinsicSize.Min without crashing.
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
    // Guard: Never use SubcomposeLayout here because HomeTimelineView wraps cards in IntrinsicSize.Min,
    // which throws IllegalStateException ("Asking for intrinsic measurements of SubcomposeLayout layouts is not supported").
    val measurePolicy = remember(trailingWidth, trailingSpacing, minRowHeight) {
        object : MeasurePolicy {
            override fun MeasureScope.measure(
                measurables: List<Measurable>,
                constraints: Constraints
            ): MeasureResult {
                val mainMeasurable = measurables[0]
                val trailingMeasurable = measurables[1]
                val spacingPx = trailingSpacing.roundToPx()
                val trailingWidthPx = trailingWidth.roundToPx()
                val minHeightPx = minRowHeight.roundToPx()
                val maxMainWidth = if (constraints.hasBoundedWidth) {
                    (constraints.maxWidth - trailingWidthPx - spacingPx).coerceAtLeast(0)
                } else {
                    mainMeasurable.maxIntrinsicWidth(constraints.maxHeight).coerceAtLeast(0)
                }

                // Guard: Measure FlowRow-bearing content at actual column width so wrapped lines never clip bottom rows like dosage
                val mainPlaceable = mainMeasurable.measure(
                    Constraints(
                        minWidth = maxMainWidth,
                        maxWidth = maxMainWidth,
                        minHeight = 0,
                        maxHeight = constraints.maxHeight
                    )
                )
                val trailingMinHeight = trailingMeasurable.minIntrinsicHeight(trailingWidthPx)
                val rowHeight = maxOf(mainPlaceable.height, minHeightPx, trailingMinHeight)
                    .coerceIn(constraints.minHeight, constraints.maxHeight)

                val trailingPlaceable = trailingMeasurable.measure(
                    Constraints.fixed(trailingWidthPx, rowHeight)
                )
                val layoutWidth = if (constraints.hasBoundedWidth) {
                    constraints.maxWidth
                } else {
                    (mainPlaceable.width + spacingPx + trailingWidthPx).coerceAtLeast(constraints.minWidth)
                }

                return layout(layoutWidth, rowHeight) {
                    val y = ((rowHeight - mainPlaceable.height) / 2).coerceAtLeast(0)
                    mainPlaceable.placeRelative(0, y)
                    val trailingX = (layoutWidth - trailingWidthPx).coerceAtLeast(0)
                    trailingPlaceable.placeRelative(trailingX, 0)
                }
            }

            override fun IntrinsicMeasureScope.minIntrinsicWidth(
                measurables: List<IntrinsicMeasurable>,
                height: Int
            ): Int {
                return measurables[0].minIntrinsicWidth(height) +
                    trailingSpacing.roundToPx() +
                    trailingWidth.roundToPx()
            }

            override fun IntrinsicMeasureScope.maxIntrinsicWidth(
                measurables: List<IntrinsicMeasurable>,
                height: Int
            ): Int {
                return measurables[0].maxIntrinsicWidth(height) +
                    trailingSpacing.roundToPx() +
                    trailingWidth.roundToPx()
            }

            override fun IntrinsicMeasureScope.minIntrinsicHeight(
                measurables: List<IntrinsicMeasurable>,
                width: Int
            ): Int {
                val trailingWidthPx = trailingWidth.roundToPx()
                val mainWidth = if (width == Constraints.Infinity || width < 0) {
                    Constraints.Infinity
                } else {
                    (width - trailingWidthPx - trailingSpacing.roundToPx()).coerceAtLeast(0)
                }
                return maxOf(
                    measurables[0].minIntrinsicHeight(mainWidth),
                    minRowHeight.roundToPx(),
                    measurables[1].minIntrinsicHeight(trailingWidthPx)
                )
            }

            override fun IntrinsicMeasureScope.maxIntrinsicHeight(
                measurables: List<IntrinsicMeasurable>,
                width: Int
            ): Int {
                val trailingWidthPx = trailingWidth.roundToPx()
                val mainWidth = if (width == Constraints.Infinity || width < 0) {
                    Constraints.Infinity
                } else {
                    (width - trailingWidthPx - trailingSpacing.roundToPx()).coerceAtLeast(0)
                }
                return maxOf(
                    measurables[0].maxIntrinsicHeight(mainWidth),
                    minRowHeight.roundToPx(),
                    measurables[1].maxIntrinsicHeight(trailingWidthPx)
                )
            }
        }
    }

    Layout(
        modifier = modifier,
        content = {
            Box(propagateMinConstraints = true) { mainContent() }
            Box(propagateMinConstraints = true) { trailingContent() }
        },
        measurePolicy = measurePolicy
    )
}
