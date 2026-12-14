/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.components.form

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.dosezy.R
import com.example.dosezy.data.model.PillShape
import com.example.dosezy.data.reference.MedicineReferenceProduct
import com.example.dosezy.ui.components.MedicinePhotoVisualPicker
import com.example.dosezy.ui.theme.dosezyFieldUnfocusedBorderColor
import com.example.dosezy.ui.theme.dosezyStrongBorder

/**
 * Card 1: Medicine Visual & Identification Card
 */
@Composable
fun MedicineIdentificationCard(
    medicineImagePath: String?,
    selectedPillShape: PillShape,
    selectedPillColor: String,
    medicationName: String,
    onImageSelected: (String?) -> Unit,
    onVisualSelected: (PillShape, String) -> Unit,
    onMedicationNameChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    isNameError: Boolean = false,
    nameErrorMessage: String? = null,
    onDraftImageCreated: ((String) -> Unit)? = null,
    referenceSuggestions: List<MedicineReferenceProduct> = emptyList(),
    onReferenceSuggestionSelected: ((MedicineReferenceProduct) -> Unit)? = null
) {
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
                    imageVector = Icons.Default.Medication,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = stringResource(R.string.form_med_name),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                MedicinePhotoVisualPicker(
                    imagePath = medicineImagePath,
                    pillShape = selectedPillShape,
                    pillColor = selectedPillColor,
                    onImageSelected = onImageSelected,
                    onVisualSelected = onVisualSelected,
                    onDraftImageCreated = onDraftImageCreated
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                shape = RoundedCornerShape(16.dp),
                value = medicationName,
                onValueChange = onMedicationNameChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp),
                placeholder = {
                    Text(
                        stringResource(R.string.form_med_name_placeholder),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                isError = isNameError,
                supportingText = if (isNameError && !nameErrorMessage.isNullOrBlank()) {
                    { Text(text = nameErrorMessage, color = MaterialTheme.colorScheme.error) }
                } else null,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = if (isNameError) MaterialTheme.colorScheme.error else Color(0xFF1193D4),
                    unfocusedBorderColor = dosezyFieldUnfocusedBorderColor(isError = isNameError),
                    errorBorderColor = MaterialTheme.colorScheme.error,
                    focusedLabelColor = Color(0xFF1193D4),
                    unfocusedLabelColor = Color(0xFF6B7280),
                    cursorColor = Color(0xFF1193D4)
                ),
                singleLine = true
            )

            if (onReferenceSuggestionSelected != null && referenceSuggestions.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                MedicineReferenceSuggestionList(
                    suggestions = referenceSuggestions,
                    onSuggestionSelected = onReferenceSuggestionSelected
                )
            }
        }
    }
}

/**
 * Offline medicine search results shown under the name field while adding a medicine.
 * Inline list (not a popup) so results stay readable with large fonts and reachable with TalkBack.
 */
@Composable
private fun MedicineReferenceSuggestionList(
    suggestions: List<MedicineReferenceProduct>,
    onSuggestionSelected: (MedicineReferenceProduct) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = stringResource(R.string.form_med_suggestions_title),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        suggestions.forEach { entry ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 1.dp,
                border = dosezyStrongBorder(width = 1.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    // Guard: Tremor-friendly touch target for each suggestion row
                    .heightIn(min = 56.dp)
                    .clickable(role = Role.Button) { onSuggestionSelected(entry) }
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val summary = entry.summaryLine()
                    if (summary.isNotBlank()) {
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Text(
            text = stringResource(R.string.form_med_suggestions_source),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
