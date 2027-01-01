/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.components.form

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.R
import com.example.dosezy.data.model.SharedStock
import com.example.dosezy.data.model.normalizeArabicDigits
import com.example.dosezy.ui.components.AppSwitch
import com.example.dosezy.ui.components.DialogCancelButton
import com.example.dosezy.ui.theme.LocalStrongBorders
import com.example.dosezy.ui.theme.dosezyFieldUnfocusedBorderColor
import com.example.dosezy.ui.theme.dosezyStrongBorder
import com.example.dosezy.utils.DosageFormatUtils

/**
 * Card 4: Inventory & Stock Tracking Card
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MedicineStockInventoryCard(
    currentStockText: String,
    onCurrentStockChange: (String) -> Unit,
    refillThresholdText: String,
    onRefillThresholdChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    medicationName: String = "",
    isSharedStockEnabled: Boolean = false,
    onSharedStockToggle: ((Boolean) -> Unit)? = null,
    availableSharedStocks: List<SharedStock> = emptyList(),
    selectedSharedStockId: String? = null,
    onSelectSharedStock: ((SharedStock) -> Unit)? = null,
    onCreateSharedStock: ((name: String, currentStock: Double?, refillThreshold: Double?) -> Unit)? = null,
    showSharedStockRequiredError: Boolean = false
) {
    var showCreateSharedDialog by rememberSaveable { mutableStateOf(false) }
    val strongBorders = LocalStrongBorders.current

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = dosezyStrongBorder()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Inventory2,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = stringResource(R.string.stock_inventory_card_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                ) {
                    Text(
                        text = stringResource(R.string.optional),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }

            if (!isSharedStockEnabled) {
                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = currentStockText,
                        onValueChange = { newVal ->
                            // Guard: Allow fractional decimal stock numbers (e.g. 29.5) while preventing multiple decimal points (#123)
                            val normalized = newVal.normalizeArabicDigits()
                            if (normalized.isEmpty() || normalized.matches(Regex("^\\d*\\.?\\d*$"))) {
                                onCurrentStockChange(newVal)
                            }
                        },
                        label = { Text(stringResource(R.string.stock_current)) },
                        placeholder = { Text(stringResource(R.string.med_stock_current_placeholder)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 56.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = dosezyFieldUnfocusedBorderColor()
                        )
                    )
                    OutlinedTextField(
                        value = refillThresholdText,
                        onValueChange = { newVal ->
                            // Guard: Allow fractional decimal refill thresholds while preventing multiple decimal points (#123)
                            val normalized = newVal.normalizeArabicDigits()
                            if (normalized.isEmpty() || normalized.matches(Regex("^\\d*\\.?\\d*$"))) {
                                onRefillThresholdChange(newVal)
                            }
                        },
                        label = { Text(stringResource(R.string.stock_refill_threshold)) },
                        placeholder = { Text(stringResource(R.string.med_stock_refill_placeholder)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 56.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = dosezyFieldUnfocusedBorderColor()
                        )
                    )
                }
            }

            if (onSharedStockToggle != null) {
                // Guard: Hide divider when Shared Stock is ON because individual stock fields above are collapsed
                if (!isSharedStockEnabled) {
                    Spacer(modifier = Modifier.height(14.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    Spacer(modifier = Modifier.height(12.dp))
                } else {
                    Spacer(modifier = Modifier.height(14.dp))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = stringResource(R.string.stock_link_shared_title),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.stock_link_shared_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    AppSwitch(
                        checked = isSharedStockEnabled,
                        onCheckedChange = onSharedStockToggle
                    )
                }

                if (isSharedStockEnabled) {
                    Spacer(modifier = Modifier.height(12.dp))

                    val trimmedMedName = medicationName.trim()
                    when {
                        trimmedMedName.isEmpty() -> {
                            Text(
                                text = stringResource(R.string.stock_shared_empty_no_name),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        availableSharedStocks.isEmpty() -> {
                            Text(
                                text = stringResource(R.string.stock_shared_empty, trimmedMedName),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        else -> {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                availableSharedStocks.forEach { stock ->
                                    val isSelected = stock.sharedStockId == selectedSharedStockId
                                    val creatorName = stock.createdByName.ifBlank {
                                        stringResource(R.string.stock_shared_unknown_creator)
                                    }
                                    val stockDisplay = stock.currentStock?.let {
                                        DosageFormatUtils.formatStockQuantity(it)
                                    } ?: "-"
                                    val refillDisplay = stock.refillThreshold?.let {
                                        DosageFormatUtils.formatStockQuantity(it)
                                    } ?: "-"

                                    // Guard: Support both Bordered (LocalStrongBorders == true) and Non-Border UI modes without forced outline fallbacks
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onSelectSharedStock?.invoke(stock) },
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (strongBorders) 0.45f else 0.75f)
                                        } else {
                                            MaterialTheme.colorScheme.surface.copy(alpha = if (strongBorders) 0.75f else 0.9f)
                                        },
                                        border = if (strongBorders) {
                                            if (isSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                                            else dosezyStrongBorder(width = 1.dp, alpha = 0.45f)
                                        } else null
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(
                                                modifier = Modifier.weight(1f).padding(end = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Surface(
                                                    shape = RoundedCornerShape(10.dp),
                                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                                    border = dosezyStrongBorder(
                                                        color = MaterialTheme.colorScheme.primary,
                                                        width = 1.dp,
                                                        alpha = 0.35f
                                                    ),
                                                    modifier = Modifier.size(36.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Group,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.padding(8.dp)
                                                    )
                                                }
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = stock.name,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.Bold,
                                                        color = MaterialTheme.colorScheme.onSurface
                                                    )
                                                    Text(
                                                        text = stringResource(R.string.stock_shared_created_by, creatorName),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                    Spacer(modifier = Modifier.height(8.dp))
                                                    FlowRow(
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        Surface(
                                                            shape = RoundedCornerShape(8.dp),
                                                            color = MaterialTheme.colorScheme.primaryContainer.copy(
                                                                alpha = if (strongBorders) 0.55f else 0.85f
                                                            ),
                                                            border = dosezyStrongBorder(
                                                                color = MaterialTheme.colorScheme.primary,
                                                                width = 1.dp,
                                                                alpha = 0.5f
                                                            )
                                                        ) {
                                                            Text(
                                                                text = stringResource(R.string.stock_shared_stock_line, stockDisplay),
                                                                style = MaterialTheme.typography.labelLarge,
                                                                fontSize = 13.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                                            )
                                                        }
                                                        Surface(
                                                            shape = RoundedCornerShape(8.dp),
                                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(
                                                                alpha = if (strongBorders) 0.65f else 0.9f
                                                            ),
                                                            border = dosezyStrongBorder(width = 1.dp, alpha = 0.45f)
                                                        ) {
                                                            Text(
                                                                text = stringResource(R.string.stock_shared_refill_line, refillDisplay),
                                                                style = MaterialTheme.typography.labelLarge,
                                                                fontSize = 13.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                            // Guard: Use squircle geometry (Rule 12) for check selector frame in both border modes
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = if (isSelected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.surfaceVariant.copy(
                                                        alpha = if (strongBorders) 0.45f else 0.75f
                                                    )
                                                },
                                                border = if (strongBorders && !isSelected) {
                                                    dosezyStrongBorder(width = 1.dp, alpha = 0.5f)
                                                } else null,
                                                modifier = Modifier.size(26.dp)
                                            ) {
                                                if (isSelected) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(
                                                            imageVector = Icons.Default.Check,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.onPrimary,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (showSharedStockRequiredError && trimmedMedName.isNotEmpty() && availableSharedStocks.none { it.sharedStockId == selectedSharedStockId }) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.stock_shared_select_required),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    if (onCreateSharedStock != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        // Guard: Support non-border mode (border = null when LocalStrongBorders is false) and avoid duplicate + icon alongside "+ New Shared Stock"
                        Surface(
                            onClick = { if (trimmedMedName.isNotEmpty()) showCreateSharedDialog = true },
                            enabled = trimmedMedName.isNotEmpty(),
                            shape = RoundedCornerShape(14.dp),
                            color = if (trimmedMedName.isNotEmpty()) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (strongBorders) 0.45f else 0.75f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                            },
                            border = if (strongBorders) {
                                dosezyStrongBorder(
                                    color = if (trimmedMedName.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    width = 1.dp,
                                    alpha = if (trimmedMedName.isNotEmpty()) 0.6f else 0.35f
                                )
                            } else null,
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 46.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.stock_new_shared_btn),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (trimmedMedName.isNotEmpty()) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateSharedDialog && onCreateSharedStock != null) {
        val defaultStockName = stringResource(R.string.stock_shared_default_name)
        var stockNameText by rememberSaveable { mutableStateOf(defaultStockName) }
        var newCurrentStockText by rememberSaveable { mutableStateOf(currentStockText) }
        var newRefillThresholdText by rememberSaveable { mutableStateOf(refillThresholdText) }
        var showNameError by rememberSaveable { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showCreateSharedDialog = false },
            shape = RoundedCornerShape(24.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            title = {
                Text(
                    text = stringResource(R.string.stock_shared_dialog_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Guard: Lock medicine name to the active form medication so shared stocks only group matching medications (#161)
                    OutlinedTextField(
                        value = medicationName.trim(),
                        onValueChange = {},
                        readOnly = true,
                        enabled = false,
                        label = { Text(stringResource(R.string.stock_shared_med_name_label)) },
                        trailingIcon = {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            disabledBorderColor = dosezyFieldUnfocusedBorderColor(),
                            disabledTextColor = MaterialTheme.colorScheme.onSurface,
                            disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )

                    OutlinedTextField(
                        value = stockNameText,
                        onValueChange = {
                            stockNameText = it
                            if (it.isNotBlank()) showNameError = false
                        },
                        label = { Text(stringResource(R.string.stock_shared_name_label)) },
                        isError = showNameError,
                        supportingText = if (showNameError) {
                            { Text(stringResource(R.string.stock_shared_name_required)) }
                        } else null,
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = dosezyFieldUnfocusedBorderColor()
                        )
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = newCurrentStockText,
                            onValueChange = { newVal ->
                                val normalized = newVal.normalizeArabicDigits()
                                if (normalized.isEmpty() || normalized.matches(Regex("^\\d*\\.?\\d*$"))) {
                                    newCurrentStockText = newVal
                                }
                            },
                            label = { Text(stringResource(R.string.stock_current)) },
                            placeholder = { Text(stringResource(R.string.med_stock_current_placeholder)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 56.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = dosezyFieldUnfocusedBorderColor()
                            )
                        )
                        OutlinedTextField(
                            value = newRefillThresholdText,
                            onValueChange = { newVal ->
                                val normalized = newVal.normalizeArabicDigits()
                                if (normalized.isEmpty() || normalized.matches(Regex("^\\d*\\.?\\d*$"))) {
                                    newRefillThresholdText = newVal
                                }
                            },
                            label = { Text(stringResource(R.string.stock_refill_threshold)) },
                            placeholder = { Text(stringResource(R.string.med_stock_refill_placeholder)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 56.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = dosezyFieldUnfocusedBorderColor()
                            )
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmedName = stockNameText.trim()
                        if (trimmedName.isEmpty()) {
                            showNameError = true
                            return@Button
                        }
                        val parsedStock = newCurrentStockText.normalizeArabicDigits().toDoubleOrNull()
                        val parsedThreshold = newRefillThresholdText.normalizeArabicDigits().toDoubleOrNull()
                        onCreateSharedStock(trimmedName, parsedStock, parsedThreshold)
                        showCreateSharedDialog = false
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = dosezyStrongBorder(
                        color = MaterialTheme.colorScheme.onPrimary,
                        width = 1.dp,
                        alpha = 0.25f
                    ),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Text(stringResource(R.string.form_save), fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                DialogCancelButton(onClick = { showCreateSharedDialog = false })
            }
        )
    }
}
