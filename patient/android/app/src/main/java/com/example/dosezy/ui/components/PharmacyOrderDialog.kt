package com.example.dosezy.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.LocalPharmacy
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import com.example.dosezy.ui.theme.dosezyFieldUnfocusedBorderColor
import com.example.dosezy.ui.theme.dosezyStrongBorder
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.dosezy.R
import com.example.dosezy.data.export.DataExporter
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.User
import com.example.dosezy.data.model.getLocalizedName
import com.example.dosezy.data.model.normalizeArabicDigits
import com.example.dosezy.ui.subscreens.PharmacySegmentedOptionButton

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun PharmacyOrderDialog(
    user: User,
    medicines: List<Medicine>,
    dataExporter: DataExporter,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    allUsers: List<User> = listOf(user)
) {
    val context = LocalContext.current
    // Guard: Key rememberSaveable on user.userId so extra family profile selections survive rotation while resetting only on profile switch
    val selectedUserIds = androidx.compose.runtime.saveable.rememberSaveable(
        user.userId,
        saver = com.example.dosezy.utils.FormStateSavers.StringSnapshotListSaver
    ) { mutableStateListOf(user.userId) }

    // Map of userId -> list of active medicines
    var allProfilesMedicines by remember {
        mutableStateOf<Map<String, List<Medicine>>>(mapOf(user.userId to medicines.filter { !it.isArchived }))
    }

    androidx.compose.runtime.LaunchedEffect(selectedUserIds.toList(), allUsers, medicines, user.userId) {
        val map = mutableMapOf<String, List<Medicine>>()
        selectedUserIds.forEach { uid ->
            if (uid == user.userId) {
                map[uid] = medicines.filter { !it.isArchived }
            } else {
                try {
                    map[uid] = dataExporter.getActiveMedicinesForUser(uid)
                } catch (e: Exception) {
                    map[uid] = emptyList()
                }
            }
        }
        allProfilesMedicines = map
    }

    val activeMedicines = remember(allProfilesMedicines) {
        allProfilesMedicines.values.flatten()
    }

    val lowStockMedicines = remember(activeMedicines) {
        activeMedicines.filter { med ->
            val stock = med.currentStock ?: return@filter false
            val threshold = med.refillThreshold ?: 0.0
            stock <= threshold || stock <= 5.0
        }
    }

    // Guard: By default the filter opens on a list that already has items (#155 Idea 4)
    var onlyLowStock by androidx.compose.runtime.saveable.rememberSaveable(user.userId) { mutableStateOf(false) }
    var hasAutoSelectedFilter by androidx.compose.runtime.saveable.rememberSaveable(user.userId) { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(activeMedicines, lowStockMedicines) {
        if (!hasAutoSelectedFilter && activeMedicines.isNotEmpty()) {
            onlyLowStock = lowStockMedicines.isNotEmpty()
            hasAutoSelectedFilter = true
        }
    }
    var supplyDays by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(30) }
    var isCustomDays by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var customDaysInput by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("28") }
    var includeStockInOrder by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var includeDosageInOrder by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }

    val displayedMedicines = remember(onlyLowStock, activeMedicines, lowStockMedicines) {
        if (onlyLowStock) lowStockMedicines else activeMedicines
    }

    // Guard: Retain user selections across filter toggles, profile changes, and rotation by not reinitializing selectedMedicineIds on displayedMedicines change
    val selectedMedicineIds = androidx.compose.runtime.saveable.rememberSaveable(
        saver = com.example.dosezy.utils.FormStateSavers.StringSnapshotListSaver
    ) {
        mutableStateListOf<String>().apply {
            addAll(displayedMedicines.map { it.medicineId })
        }
    }
    val knownMedicineIds = androidx.compose.runtime.saveable.rememberSaveable(
        saver = com.example.dosezy.utils.FormStateSavers.StringMutableSetSaver
    ) { mutableSetOf<String>().apply { addAll(displayedMedicines.map { it.medicineId }) } }

    androidx.compose.runtime.LaunchedEffect(displayedMedicines) {
        displayedMedicines.forEach { med ->
            if (knownMedicineIds.add(med.medicineId)) {
                if (med.medicineId !in selectedMedicineIds) {
                    selectedMedicineIds.add(med.medicineId)
                }
            }
        }
    }

    val customQuantities = androidx.compose.runtime.saveable.rememberSaveable(
        saver = com.example.dosezy.utils.FormStateSavers.StringIntSnapshotMapSaver
    ) { mutableStateMapOf<String, Int>() }
    val userEditedMedicineIds = androidx.compose.runtime.saveable.rememberSaveable(
        saver = com.example.dosezy.utils.FormStateSavers.StringMutableSetSaver
    ) { mutableSetOf<String>() }

    // Calculate default quantity for a medicine given supply days
    fun calculateDefaultQty(med: Medicine, days: Int): Int {
        val owner = allUsers.find { it.userId == med.userId }
        val userLocale = owner?.let { com.example.dosezy.utils.LocaleHelper.getLocale(it.language, context) }
            ?: java.util.Locale.getDefault()
        val weekendDays = com.example.dosezy.utils.TimeFormatUtils.resolveWeekendDayOfWeeks(owner?.weekendDays, userLocale)
        return med.calculateRefillQuantity(days, weekendDays)
    }

    // Guard: Only initialize default quantities for medicines not manually adjusted by the user to preserve stepper edits across filter and profile changes
    androidx.compose.runtime.LaunchedEffect(displayedMedicines, supplyDays) {
        displayedMedicines.forEach { med ->
            if (med.medicineId !in userEditedMedicineIds) {
                customQuantities[med.medicineId] = calculateDefaultQty(med, supplyDays)
            }
        }
    }

    val selectedMedicinesList = remember(displayedMedicines, selectedMedicineIds.toList()) {
        displayedMedicines.filter { it.medicineId in selectedMedicineIds }
    }

    val isCustomDaysValid = !isCustomDays ||
        (customDaysInput.normalizeArabicDigits().toIntOrNull()?.let { it in 1..365 } == true)

    val orderText = remember(allProfilesMedicines, displayedMedicines, selectedMedicinesList, supplyDays, isCustomDaysValid, customQuantities.toMap(), includeStockInOrder, includeDosageInOrder) {
        if (selectedMedicinesList.isEmpty() || !isCustomDaysValid) ""
        else {
            val selectedUsers = allUsers.filter { it.userId in selectedUserIds }
            // Guard: Restrict generated order text strictly to currently filtered/displayed medicines so Low-Stock filter matches exported lines
            val displayedIds = displayedMedicines.map { it.medicineId }.toSet()
            val profilesWithMeds = selectedUsers.map { u ->
                val userMeds = (allProfilesMedicines[u.userId] ?: emptyList()).filter { med ->
                    med.medicineId in selectedMedicineIds && med.medicineId in displayedIds
                }
                u to userMeds
            }.filter { it.second.isNotEmpty() }

            dataExporter.generateConsolidatedPharmacyOrderText(
                profilesWithMedicines = profilesWithMeds,
                supplyDays = supplyDays,
                customQuantities = customQuantities.toMap(),
                includeStock = includeStockInOrder,
                includeDosage = includeDosageInOrder
            )
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = modifier
                .fillMaxWidth(0.94f)
                .padding(vertical = 20.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            border = dosezyStrongBorder()
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.ReceiptLong,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.pharmacy_order_title),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = user.fullName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.cancel),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Guard: Non-clinical estimation notice to prevent clinical dosage assumptions (#FDA, #MDR)
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.pharmacy_refill_estimation_disclaimer),
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Multi-Profile Selection (if multiple users exist)
                if (allUsers.size > 1) {
                    Text(
                        text = stringResource(R.string.pharmacy_order_profile_filter),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        allUsers.forEach { profile ->
                            val isSelected = profile.userId in selectedUserIds
                            val strongBorders = com.example.dosezy.ui.theme.LocalStrongBorders.current
                            Surface(
                                onClick = {
                                    if (isSelected) {
                                        if (selectedUserIds.size > 1) {
                                            selectedUserIds.remove(profile.userId)
                                        }
                                    } else {
                                        selectedUserIds.add(profile.userId)
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                },
                                border = if (strongBorders) {
                                    if (isSelected) androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                                    else dosezyStrongBorder(width = 1.dp)
                                } else null
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Text(
                                        text = profile.fullName,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                }

                // Scope Filter (Low Stock vs All)
                Text(
                    text = stringResource(R.string.pharmacy_order_refill_filter),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PharmacySegmentedOptionButton(
                        text = "${stringResource(R.string.pharmacy_order_scope_low_stock)} (${lowStockMedicines.size})",
                        selected = onlyLowStock,
                        onClick = { onlyLowStock = true },
                        height = 44.dp,
                        fontSize = 13.sp,
                        horizontalPadding = 8.dp,
                        modifier = Modifier.weight(1f)
                    )

                    PharmacySegmentedOptionButton(
                        text = "${stringResource(R.string.pharmacy_order_scope_all)} (${activeMedicines.size})",
                        selected = !onlyLowStock,
                        onClick = { onlyLowStock = false },
                        height = 44.dp,
                        fontSize = 13.sp,
                        horizontalPadding = 8.dp,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Days of Supply Selection
                Text(
                    text = stringResource(R.string.pharmacy_order_days_supply),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                val presetDays = listOf(15, 30, 60, 90)
                val isCustomSelected = isCustomDays || supplyDays !in presetDays
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presetDays.forEach { days ->
                        val isSelected = !isCustomSelected && supplyDays == days
                        PharmacySegmentedOptionButton(
                            text = stringResource(R.string.pharmacy_order_days_format_short, days),
                            selected = isSelected,
                            onClick = {
                                isCustomDays = false
                                supplyDays = days
                            },
                            height = 36.dp,
                            fontSize = 11.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Guard: Custom supply days chip allows patient or caregiver to specify non-standard order durations (e.g. 7, 14, 21, 28 days) (#128)
                    PharmacySegmentedOptionButton(
                        text = if (isCustomSelected && isCustomDaysValid && supplyDays !in presetDays) {
                            stringResource(R.string.pharmacy_order_days_format_short, supplyDays)
                        } else {
                            stringResource(R.string.pharmacy_order_days_custom)
                        },
                        selected = isCustomSelected,
                        onClick = {
                            isCustomDays = true
                            val parsed = customDaysInput.normalizeArabicDigits().filter { it.isDigit() }.toIntOrNull()
                            if (parsed != null && parsed in 1..365) {
                                supplyDays = parsed
                            } else {
                                customDaysInput = "28"
                                supplyDays = 28
                            }
                        },
                        height = 36.dp,
                        fontSize = 11.sp,
                        horizontalPadding = 2.dp,
                        modifier = Modifier.weight(1.15f)
                    )
                }

                if (isCustomSelected) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = customDaysInput,
                            onValueChange = { newVal ->
                                val normalized = newVal.normalizeArabicDigits().filter { it.isDigit() }
                                if (normalized.length <= 3) {
                                    customDaysInput = normalized
                                    val parsed = normalized.toIntOrNull()
                                    if (parsed != null && parsed in 1..365) {
                                        supplyDays = parsed
                                    }
                                }
                            },
                            label = {
                                Text(
                                    text = stringResource(R.string.pharmacy_order_custom_days_label),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            placeholder = { Text(stringResource(R.string.pharmacy_order_custom_days_placeholder)) },
                            singleLine = true,
                            isError = isCustomDays && !isCustomDaysValid,
                            supportingText = if (isCustomDays && !isCustomDaysValid) {
                                { Text("1 - 365") }
                            } else null,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Done
                            ),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = if (isCustomDays && !isCustomDaysValid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = dosezyFieldUnfocusedBorderColor(isError = isCustomDays && !isCustomDaysValid),
                                errorBorderColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 56.dp),
                            trailingIcon = {
                                Text(
                                    text = stringResource(R.string.unit_days_suffix),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(end = 12.dp)
                                )
                            }
                        )

                        // Decrement button (-)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .size(48.dp)
                                .clickable {
                                    // Guard: Clamp both stepper bounds within 1..365 so manual >365 input cannot remain out of range
                                    val current = customDaysInput.normalizeArabicDigits().toIntOrNull() ?: supplyDays
                                    val next = (current - 1).coerceIn(1, 365)
                                    customDaysInput = next.toString()
                                    supplyDays = next
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "-",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 22.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // Increment button (+)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .size(48.dp)
                                .clickable {
                                    val current = customDaysInput.normalizeArabicDigits().toIntOrNull() ?: supplyDays
                                    val next = (current + 1).coerceIn(1, 365)
                                    customDaysInput = next.toString()
                                    supplyDays = next
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "+",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 20.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // Guard: Single 14dp vertical spacer; duplicate spacer caused layout overflow on smaller viewports
                Spacer(modifier = Modifier.height(14.dp))

                // Options: Dosage & Stock privacy toggles
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { includeDosageInOrder = !includeDosageInOrder }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = includeDosageInOrder,
                            onCheckedChange = { includeDosageInOrder = it },
                            colors = CheckboxDefaults.colors(
                                checkedColor = MaterialTheme.colorScheme.primary
                            )
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.pharmacy_order_include_dosage),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { includeStockInOrder = !includeStockInOrder }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = includeStockInOrder,
                            onCheckedChange = { includeStockInOrder = it },
                            colors = CheckboxDefaults.colors(
                                checkedColor = MaterialTheme.colorScheme.primary
                            )
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.pharmacy_order_include_stock),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Medicine Selection Checklist
                if (displayedMedicines.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.pharmacy_order_medicines_include, selectedMedicinesList.size, displayedMedicines.size),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))

                    val selectedUsersList = allUsers.filter { it.userId in selectedUserIds }
                    val isMultiProfileSelected = selectedUsersList.size > 1

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = dosezyStrongBorder(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            @Composable
                            fun MedicineItemRow(med: Medicine) {
                                val isChecked = med.medicineId in selectedMedicineIds
                                val currentQty = customQuantities[med.medicineId] ?: calculateDefaultQty(med, supplyDays)
                                val unitSuffix = com.example.dosezy.utils.DosageFormatUtils.formatPharmacyRowContainerSuffix(
                                    med.dosageUnit,
                                    med.pillShape,
                                    currentQty
                                )

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { checked ->
                                            if (checked) {
                                                if (med.medicineId !in selectedMedicineIds) {
                                                    selectedMedicineIds.add(med.medicineId)
                                                }
                                            } else {
                                                selectedMedicineIds.remove(med.medicineId)
                                            }
                                        },
                                        modifier = Modifier.size(48.dp),
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = MaterialTheme.colorScheme.primary
                                        )
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable {
                                                if (isChecked) {
                                                    selectedMedicineIds.remove(med.medicineId)
                                                } else {
                                                    selectedMedicineIds.add(med.medicineId)
                                                }
                                            }
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = med.medicationName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                // Guard: Allow dosage suffix space so long medicine names ellipsize instead of clipping dosage off-screen
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (includeDosageInOrder) {
                                                val metaLabel = com.example.dosezy.utils.DosageFormatUtils.formatLocalizedPharmacyItemMeta(context, med)
                                                if (metaLabel.isNotBlank()) {
                                                    Text(
                                                        text = " ($metaLabel)",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                        if (includeStockInOrder && med.currentStock != null) {
                                            // Guard: Use DosageFormatUtils.formatLocalizedStockUnit to display countable units instead of chemical strengths (MG, MCG, MEQ) for stock (#129)
                                            val stockUnitStr = com.example.dosezy.utils.DosageFormatUtils.formatLocalizedStockUnit(
                                                unit = med.dosageUnit,
                                                shape = med.pillShape,
                                                quantity = med.currentStock
                                            )
                                            val stockStr = com.example.dosezy.utils.DosageFormatUtils.formatStockQuantity(med.currentStock)
                                            Text(
                                                text = stringResource(R.string.pharmacy_order_current_stock, stockStr, stockUnitStr),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.outline
                                            )
                                        }
                                    }

                                    // Compact Stepper
                                    if (isChecked) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(MaterialTheme.colorScheme.surface)
                                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                        ) {
                                            Surface(
                                                onClick = {
                                                    if (currentQty > 1) {
                                                        userEditedMedicineIds.add(med.medicineId)
                                                        customQuantities[med.medicineId] = currentQty - 1
                                                    }
                                                },
                                                enabled = currentQty > 1,
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.surfaceVariant,
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Text(
                                                        text = "−",
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 16.sp,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }

                                            Text(
                                                text = "$currentQty$unitSuffix",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier
                                                    .widthIn(min = 28.dp, max = 96.dp)
                                                    .padding(horizontal = 4.dp),
                                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                                color = MaterialTheme.colorScheme.primary
                                            )

                                            Surface(
                                                onClick = {
                                                    userEditedMedicineIds.add(med.medicineId)
                                                    customQuantities[med.medicineId] = currentQty + 1
                                                },
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Text(
                                                        text = "+",
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 16.sp,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (isMultiProfileSelected) {
                                selectedUsersList.forEach { profileUser ->
                                    val profileMeds = (allProfilesMedicines[profileUser.userId] ?: emptyList()).filter { med ->
                                        if (onlyLowStock) {
                                            val stock = med.currentStock ?: return@filter false
                                            val threshold = med.refillThreshold ?: 0.0
                                            stock <= threshold || stock <= 5.0
                                        } else true
                                    }
                                    if (profileMeds.isNotEmpty()) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 4.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "👤 ${profileUser.fullName}",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                                Spacer(modifier = Modifier.weight(1f))
                                                val count = profileMeds.count { it.medicineId in selectedMedicineIds }
                                                Text(
                                                    text = "$count/${profileMeds.size}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }

                                        profileMeds.forEach { med ->
                                            MedicineItemRow(med)
                                        }
                                    }
                                }
                            } else {
                                displayedMedicines.forEach { med ->
                                    MedicineItemRow(med)
                                }
                            }
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.pharmacy_order_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Live Preview (Fully visible without scroll)
                Text(
                    text = stringResource(R.string.pharmacy_order_markdown_preview),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    border = dosezyStrongBorder(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier.padding(12.dp)
                    ) {
                        SelectionContainer {
                            Text(
                                text = if (orderText.isNotBlank()) orderText else stringResource(R.string.pharmacy_order_empty),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Bottom Action Buttons with consistent grayed-out disabled states (#155 Idea 3)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            if (orderText.isNotBlank() && isCustomDaysValid) {
                                dataExporter.copyToClipboard(orderText)
                            }
                        },
                        enabled = orderText.isNotBlank() && isCustomDaysValid,
                        shape = RoundedCornerShape(14.dp), // Squircle per Rule 12
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                            disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.pharmacy_order_copy),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            maxLines = 1
                        )
                    }

                    Button(
                        onClick = {
                            if (orderText.isNotBlank() && isCustomDaysValid) {
                                dataExporter.shareText(orderText, context.getString(R.string.pharmacy_order_title))
                                onDismiss()
                            }
                        },
                        enabled = orderText.isNotBlank() && isCustomDaysValid,
                        shape = RoundedCornerShape(14.dp), // Squircle per Rule 12
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                            disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        ),
                        modifier = Modifier
                            .weight(1.3f)
                            .height(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.pharmacy_order_share),
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
