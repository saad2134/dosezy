/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.components.form

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.filled.Vaccines
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.R
import com.example.dosezy.ui.components.AppSwitch
import com.example.dosezy.ui.components.mirrorInRtl
import com.example.dosezy.ui.theme.dosezyFieldUnfocusedBorderColor
import com.example.dosezy.ui.theme.dosezyStrongBorder
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.MedicationForm
import com.example.dosezy.data.model.getLocalizedName
import com.example.dosezy.data.model.normalizeArabicDigits
import com.example.dosezy.data.reference.MedicineReferenceVariant

/**
 * Step 1: Dosage & Strength Card (#145, F13)
 * Displays base intake dosage amount and dosage unit dropdown menu.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MedicineDosageCard(
    dosage: String,
    onDosageChange: (String) -> Unit,
    selectedDosageUnit: DosageUnit,
    onDosageUnitChange: (DosageUnit) -> Unit,
    modifier: Modifier = Modifier,
    isDosageError: Boolean = false,
    dosageErrorMessage: String? = null,
    referenceStrengthOptions: List<MedicineReferenceVariant> = emptyList(),
    referenceOptionsIncludeForm: Boolean = false,
    selectedReferenceVariant: MedicineReferenceVariant? = null,
    onReferenceVariantSelected: ((MedicineReferenceVariant) -> Unit)? = null,
    selectedMedicationForm: MedicationForm? = null,
    onMedicationFormChange: ((MedicationForm?) -> Unit)? = null,
    isDetailInNotes: Boolean = false,
    onCopyDetailToNotes: ((String) -> Unit)? = null,
    onRemoveDetailFromNotes: ((String) -> Unit)? = null
) {
    var dosageUnitExpanded by remember { mutableStateOf(false) }
    var formDropdownExpanded by remember { mutableStateOf(false) }
    var lastNonNoneUnit by remember {
        mutableStateOf(if (selectedDosageUnit != DosageUnit.NONE) selectedDosageUnit else DosageUnit.MG)
    }
    if (selectedDosageUnit != DosageUnit.NONE && lastNonNoneUnit != selectedDosageUnit) {
        lastNonNoneUnit = selectedDosageUnit
    }
    val isNoSpecificDosage = selectedDosageUnit == DosageUnit.NONE

    // Guard: Intercept back press when dropdown menus are open so back closes menu instead of popping form step (#BUG-FORM-BACK-DROPDOWN)
    BackHandler(enabled = dosageUnitExpanded || formDropdownExpanded) {
        dosageUnitExpanded = false
        formDropdownExpanded = false
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = dosezyStrongBorder()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Vaccines,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = stringResource(R.string.form_dosage_card_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (onReferenceVariantSelected != null && referenceStrengthOptions.isNotEmpty()) {
                ReferenceStrengthOptions(
                    options = referenceStrengthOptions,
                    includeForm = referenceOptionsIncludeForm,
                    selected = selectedReferenceVariant,
                    onSelected = onReferenceVariantSelected
                )
                Spacer(modifier = Modifier.height(14.dp))
            }

            if (!isNoSpecificDosage) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        shape = RoundedCornerShape(16.dp),
                        value = dosage,
                        onValueChange = onDosageChange,
                        modifier = Modifier
                            .weight(1.3f)
                            .defaultMinSize(minHeight = 56.dp),
                        label = { Text(stringResource(R.string.form_dosage)) },
                        placeholder = { Text(stringResource(R.string.form_dosage_placeholder)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        isError = isDosageError,
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = if (isDosageError) MaterialTheme.colorScheme.error else Color(0xFF1193D4),
                            unfocusedBorderColor = dosezyFieldUnfocusedBorderColor(isError = isDosageError),
                            errorBorderColor = MaterialTheme.colorScheme.error
                        )
                    )

                    ExposedDropdownMenuBox(
                        expanded = dosageUnitExpanded,
                        onExpandedChange = { dosageUnitExpanded = !dosageUnitExpanded },
                        modifier = Modifier.weight(1f)
                    ) {
                        OutlinedTextField(
                            shape = RoundedCornerShape(16.dp),
                            value = selectedDosageUnit.getLocalizedName(),
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(stringResource(R.string.form_dosage_unit)) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 56.dp)
                                .menuAnchor(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color(0xFF1193D4),
                                unfocusedBorderColor = dosezyFieldUnfocusedBorderColor()
                            ),
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = dosageUnitExpanded)
                            }
                        )

                        ExposedDropdownMenu(
                            expanded = dosageUnitExpanded,
                            onDismissRequest = { dosageUnitExpanded = false },
                            modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                        ) {
                            DosageUnit.values().filter { it != DosageUnit.NONE }.forEach { unit ->
                                DropdownMenuItem(
                                    text = { Text(unit.getLocalizedName()) },
                                    onClick = {
                                        onDosageUnitChange(unit)
                                        dosageUnitExpanded = false
                                    },
                                    modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                                )
                            }
                        }
                    }
                }

                // Quick fractional dose chips for discrete units (tablets, capsules, sachets, and scoops)
                if (selectedDosageUnit == DosageUnit.TABLET || selectedDosageUnit == DosageUnit.CAPSULE ||
                    selectedDosageUnit == DosageUnit.SACHET || selectedDosageUnit == DosageUnit.SCOOP) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val quickDoses = listOf("0.5" to "½", "1" to "1", "1.5" to "1½", "2" to "2")
                        val normalizedInputDouble = dosage.normalizeArabicDigits().trim().toDoubleOrNull()
                        quickDoses.forEach { (value, label) ->
                            val isSelected = normalizedInputDouble?.let { it == value.toDoubleOrNull() } ?: (dosage.trim() == value)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                border = if (isSelected) null else dosezyStrongBorder(width = 1.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onDosageChange(value) }
                            ) {
                                Row(
                                    // Guard: Avoid fillMaxSize inside heightIn(min = ...) so quick-dose chips stay 48dp+ instead of stretching in bounded layouts
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .padding(horizontal = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 14.sp
                                        ),
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }

                if (isDosageError && !dosageErrorMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = dosageErrorMessage,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }

                // Inline helper when a concentration (e.g. "0.5 mg/mL") or combo variant cannot be auto-filled as a single dose amount
                val supplementalDetail = selectedReferenceVariant?.let { variant ->
                    variant.supplementalNotesText(doseAutofilled = variant.strengthDose() != null).takeIf { it.isNotBlank() }
                }
                if (supplementalDetail != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = dosezyStrongBorder(width = 1.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val infoBorder = dosezyStrongBorder(color = MaterialTheme.colorScheme.primary, width = 1.dp)
                            // Guard: Frame info icon in squircle matching UI Frame Geometry rule (Rule 12)
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                                    .then(if (infoBorder != null) Modifier.border(infoBorder, RoundedCornerShape(9.dp)) else Modifier),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Text(
                                text = stringResource(R.string.form_med_concentration_hint, supplementalDetail),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            if (onCopyDetailToNotes != null) {
                                val canUndoFromNotes = isDetailInNotes && onRemoveDetailFromNotes != null
                                val isActionEnabled = !isDetailInNotes || canUndoFromNotes
                                // Guard: Allow toggling "Added to notes" back off so users can undo accidental additions directly from Stage 1
                                val chipBorder = if (isDetailInNotes) {
                                    dosezyStrongBorder(color = MaterialTheme.colorScheme.primary, width = 1.dp, alpha = 0.35f)
                                } else {
                                    dosezyStrongBorder(width = 1.dp)
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isDetailInNotes) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                    },
                                    border = chipBorder,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(enabled = isActionEnabled) {
                                            if (isDetailInNotes) {
                                                onRemoveDetailFromNotes?.invoke(supplementalDetail)
                                            } else {
                                                onCopyDetailToNotes(supplementalDetail)
                                            }
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = stringResource(
                                                if (isDetailInNotes) R.string.form_med_copied_to_notes else R.string.form_med_copy_to_notes
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (isDetailInNotes) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                        if (canUndoFromNotes) {
                                            Icon(
                                                imageVector = Icons.Default.Undo,
                                                contentDescription = stringResource(R.string.btn_undo),
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier
                                                    .size(14.dp)
                                                    .mirrorInRtl()
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }

            // Optional toggle allowing blank dosage for supplements or vitamins (#189)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                        if (isNoSpecificDosage) {
                            onDosageUnitChange(lastNonNoneUnit)
                        } else {
                            onDosageUnitChange(DosageUnit.NONE)
                            onDosageChange("")
                        }
                    }
                    .padding(vertical = 4.dp, horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.form_no_specific_dosage_toggle),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.form_no_specific_dosage_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                AppSwitch(
                    checked = isNoSpecificDosage,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            onDosageUnitChange(DosageUnit.NONE)
                            onDosageChange("")
                        } else {
                            onDosageUnitChange(lastNonNoneUnit)
                        }
                    },
                    checkedTrackColor = MaterialTheme.colorScheme.primary
                )
            }

            // Optional Medication Form label (pill, tablet, capsule, gelcap, injection, inhalation, drops, etc.) (#189)
            if (onMedicationFormChange != null) {
                Spacer(modifier = Modifier.height(12.dp))
                ExposedDropdownMenuBox(
                    expanded = formDropdownExpanded,
                    onExpandedChange = { formDropdownExpanded = !formDropdownExpanded },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        shape = RoundedCornerShape(16.dp),
                        value = selectedMedicationForm?.getLocalizedName()
                            ?: stringResource(R.string.medication_form_none),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.form_medication_form_label)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp)
                            .menuAnchor(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF1193D4),
                            unfocusedBorderColor = dosezyFieldUnfocusedBorderColor()
                        ),
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = formDropdownExpanded)
                        }
                    )

                    ExposedDropdownMenu(
                        expanded = formDropdownExpanded,
                        onDismissRequest = { formDropdownExpanded = false },
                        modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.medication_form_none)) },
                            onClick = {
                                onMedicationFormChange(null)
                                formDropdownExpanded = false
                            },
                            modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                        )
                        MedicationForm.values().forEach { medForm ->
                            DropdownMenuItem(
                                text = { Text(medForm.getLocalizedName()) },
                                onClick = {
                                    onMedicationFormChange(medForm)
                                    formDropdownExpanded = false
                                },
                                modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Strengths/forms the medicine picked from offline search is sold in. Tapping one fills the dose
 * amount and unit (or only the unit for liquids and combinations), so the medicine name stays clean.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReferenceStrengthOptions(
    options: List<MedicineReferenceVariant>,
    includeForm: Boolean,
    selected: MedicineReferenceVariant?,
    onSelected: (MedicineReferenceVariant) -> Unit
) {
    var showAll by remember(options) { mutableStateOf(false) }
    // Guard: Keep the selected option visible even when it sits beyond the collapsed limit
    val visible = if (showAll || options.size <= COLLAPSED_STRENGTH_OPTIONS) {
        options
    } else {
        (options.take(COLLAPSED_STRENGTH_OPTIONS) + listOfNotNull(selected?.takeIf { it !in options.take(COLLAPSED_STRENGTH_OPTIONS) }))
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.form_med_strengths_title),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            visible.forEach { option ->
                val isSelected = option == selected
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                    border = if (isSelected) null else dosezyStrongBorder(width = 1.dp),
                    modifier = Modifier
                        // Guard: Tremor-friendly touch target for each strength option
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .semantics { this.selected = isSelected }
                        .clickable(role = Role.RadioButton) { onSelected(option) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = option.optionLabel(includeForm),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
            if (!showAll && options.size > COLLAPSED_STRENGTH_OPTIONS) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    border = dosezyStrongBorder(width = 1.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button) { showAll = true }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.form_med_strengths_show_all, options.size),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

internal fun toggleReferenceDetailInNotes(
    currentNotes: String,
    detail: String,
    include: Boolean
): String {
    val trimmedDetail = detail.trim()
    if (trimmedDetail.isBlank()) return currentNotes
    return if (include) {
        when {
            currentNotes.isBlank() -> trimmedDetail
            currentNotes.contains(trimmedDetail) -> currentNotes
            else -> "${currentNotes.trimEnd()}\n$trimmedDetail"
        }
    } else {
        if (!currentNotes.contains(trimmedDetail)) return currentNotes
        currentNotes.lines().mapNotNull { line ->
            when {
                line.trim() == trimmedDetail -> null
                line.contains(trimmedDetail) -> line.replace(trimmedDetail, "").trim().takeIf { it.isNotEmpty() }
                else -> line
            }
        }.joinToString("\n").trim()
    }
}

private const val COLLAPSED_STRENGTH_OPTIONS = 12
